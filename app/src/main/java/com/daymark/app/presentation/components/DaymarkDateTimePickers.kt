package com.daymark.app.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DaymarkDatePickerDialog(
    initialDate: LocalDate,
    onDateSelected: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    val initialMillis = initialDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    datePickerState.selectedDateMillis?.let { millis ->
                        val picked = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                        onDateSelected(picked)
                    }
                    onDismiss()
                },
            ) {
                Text("Select")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    ) {
        val reducedMotion = com.daymark.app.presentation.motion.LocalReducedMotion.current
        val transitionState = androidx.compose.runtime.remember {
            androidx.compose.animation.core.MutableTransitionState(reducedMotion)
        }
        androidx.compose.runtime.LaunchedEffect(Unit) {
            transitionState.targetState = true
        }
        androidx.compose.animation.AnimatedVisibility(
            visibleState = transitionState,
            enter = if (reducedMotion) {
                androidx.compose.animation.EnterTransition.None
            } else {
                androidx.compose.animation.fadeIn(
                    com.daymark.app.presentation.motion.DaymarkMotionTokens.specEnter(
                        reducedMotion = false,
                        durationMillis = com.daymark.app.presentation.motion.DaymarkMotionTokens.DURATION_MODAL_ENTER,
                    ),
                )
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DaymarkTimePickerDialog(
    title: String,
    initialTime: LocalTime,
    onTimeSelected: (LocalTime) -> Unit,
    onClear: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val timePickerState = androidx.compose.runtime.key(title, initialTime) {
        rememberTimePickerState(
            initialHour = initialTime.hour,
            initialMinute = initialTime.minute,
            is24Hour = true,
        )
    }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(title) {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }

    com.daymark.app.presentation.motion.DaymarkAnimatedModal(
        visible = true,
        onDismissRequest = onDismiss,
    ) {
        com.daymark.app.presentation.motion.DaymarkModalScaffold(
            title = {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    TimePicker(state = timePickerState)
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.SpaceBetween) {
                    if (onClear != null) {
                        TextButton(
                            onClick = {
                                onClear()
                                onDismiss()
                            },
                        ) {
                            Text("Clear")
                        }
                    }
                    TextButton(onClick = onDismiss) {
                        Text("Cancel")
                    }
                    TextButton(
                        onClick = {
                            onTimeSelected(LocalTime.of(timePickerState.hour, timePickerState.minute))
                        },
                    ) {
                        Text("OK")
                    }
                }
            },
        )
    }
}
