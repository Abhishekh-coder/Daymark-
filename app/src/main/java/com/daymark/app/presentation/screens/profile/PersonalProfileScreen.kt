package com.daymark.app.presentation.screens.profile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.daymark.app.presentation.motion.daymarkPressFeedback
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.daymark.app.presentation.components.DaymarkSectionCard
import com.daymark.app.presentation.components.DaymarkSubScreenHeader
import com.daymark.app.presentation.components.DaymarkTextField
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
                onBackClick = onBack,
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
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.size(80.dp),
                    ) {
                        val reducedMotion = com.daymark.app.presentation.motion.LocalReducedMotion.current
                        Box(contentAlignment = Alignment.Center) {
                            androidx.compose.animation.AnimatedContent(
                                targetState = initials,
                                transitionSpec = {
                                    androidx.compose.animation.ContentTransform(
                                        targetContentEnter = if (reducedMotion) {
                                            androidx.compose.animation.EnterTransition.None
                                        } else {
                                            androidx.compose.animation.fadeIn(
                                                com.daymark.app.presentation.motion.DaymarkMotionTokens.specSmall(false),
                                            )
                                        },
                                        initialContentExit = if (reducedMotion) {
                                            androidx.compose.animation.ExitTransition.None
                                        } else {
                                            androidx.compose.animation.fadeOut(
                                                com.daymark.app.presentation.motion.DaymarkMotionTokens.specMicro(false),
                                            )
                                        },
                                    )
                                },
                                label = "profileInitials",
                            ) { textInitials ->
                                Text(
                                    text = textInitials,
                                    style = MaterialTheme.typography.displayMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                    }
                    TextButton(onClick = {}) {
                        Text(
                            text = "Change Local Photo",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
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
                    interactionSource = saveInteraction,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .daymarkPressFeedback(saveInteraction),
                ) {
                    Text("Save Profile", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
