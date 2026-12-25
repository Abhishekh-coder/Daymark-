package com.daymark.app.presentation.screens.edittask

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.daymark.app.presentation.motion.DaymarkAnimatedModal
import com.daymark.app.presentation.motion.DaymarkModalScaffold
import com.daymark.app.presentation.motion.DaymarkMotionTokens
import com.daymark.app.presentation.motion.daymarkPointerHoverOverlay
import com.daymark.app.presentation.motion.daymarkPressFeedback
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.daymark.app.domain.model.RecurringEditScope
import com.daymark.app.presentation.components.DaymarkDatePickerDialog
import com.daymark.app.presentation.components.DaymarkSectionCard
import com.daymark.app.presentation.components.DaymarkSubScreenHeader
import com.daymark.app.presentation.components.DaymarkTextField
import com.daymark.app.presentation.components.DaymarkTimePickerDialog
import com.daymark.app.presentation.components.EisenhowerPrioritySelector
import com.daymark.app.presentation.components.LocalReminderConfigurationContent
import com.daymark.app.presentation.components.RecurrenceConfigurationContent
import com.daymark.app.presentation.theme.DaymarkMonoTextStyle
import com.daymark.app.presentation.theme.DaymarkSizes
import com.daymark.app.presentation.theme.DaymarkSpacing
import com.daymark.app.presentation.theme.rememberDaymarkLayoutSpec
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private val EditDateFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
private val EditTimeFmt = DateTimeFormatter.ofPattern("HH:mm")

private enum class EditTimePickerTarget {
    START,
    END,
    DUE,
}

@Composable
fun EditTaskScreen(
    viewModel: EditTaskViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var activeTimePicker by rememberSaveable { mutableStateOf<EditTimePickerTarget?>(null) }
    var handledActionToken by remember { mutableStateOf(state.completedActionToken) }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    val handleExitRequest = {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        if (state.hasUnsavedChanges && !state.isSaving) {
            showDiscardDialog = true
        } else {
            onBack()
        }
    }

    BackHandler(enabled = state.hasUnsavedChanges && !state.isSaving) {
        handleExitRequest()
    }

    LaunchedEffect(state.completedActionToken) {
        if (state.completedActionToken > handledActionToken) {
            handledActionToken = state.completedActionToken
            onBack()
        }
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
                title = "Edit Task",
                onBackClick = handleExitRequest,
                trailingContent = {
                    if (!state.notFound && !state.isLoading) {
                        IconButton(
                            onClick = { showDeleteDialog = true },
                            modifier = Modifier.size(DaymarkSizes.TouchTargetMin),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Delete,
                                contentDescription = "Delete Task",
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                },
            )

            val layoutSpec = rememberDaymarkLayoutSpec()
            when {
                state.isLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                state.notFound -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(
                                horizontal = layoutSpec.horizontalGutter,
                                vertical = DaymarkSpacing.GutterMd,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        DaymarkSectionCard(
                            modifier = Modifier.widthIn(max = layoutSpec.maxContentWidth),
                        ) {
                            Text(
                                text = "Task not found",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "This task may have been deleted from your local database.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(onClick = onBack) {
                                Text("Go Back")
                            }
                        }
                    }
                }
                else -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxHeight()
                                .widthIn(max = layoutSpec.maxContentWidth)
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .imePadding()
                                .padding(
                                    horizontal = layoutSpec.horizontalGutter,
                                    vertical = DaymarkSpacing.GutterMd,
                                ),
                            verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterLg),
                        ) {
                        DaymarkSectionCard {
                            Text(
                                text = "Task Details",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            DaymarkTextField(
                                value = state.title,
                                onValueChange = viewModel::updateTitle,
                                label = "Task Title",
                                required = true,
                                isError = state.titleError != null,
                                supportingText = state.titleError,
                            )
                            DaymarkTextField(
                                value = state.description,
                                onValueChange = viewModel::updateDescription,
                                label = "Description",
                                singleLine = false,
                                minLines = 3,
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm)) {
                            Text(
                                text = "Eisenhower Priority",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            EisenhowerPrioritySelector(
                                selectedPriority = state.priority,
                                onPrioritySelected = viewModel::selectPriority,
                                showSubtitles = false,
                            )
                        }

                        // Schedule & Recurrence Section
                        DaymarkSectionCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Schedule & Recurrence",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                if (state.isOverdue) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.errorContainer,
                                    ) {
                                        Text(
                                            text = "Overdue",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        )
                                    }
                                } else if (state.isLate) {
                                    val semantic = com.daymark.app.presentation.theme.LocalDaymarkColors.current
                                    Surface(
                                        shape = CircleShape,
                                        color = semantic.warningContainer,
                                    ) {
                                        Text(
                                            text = "Late",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = semantic.warning,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                            }

                            EditPickerBox(
                                label = "Due Date",
                                value = state.dueDate.format(EditDateFmt),
                                onClick = { showDatePicker = true },
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
                            ) {
                                EditPickerBox(
                                    label = "Start Time (Block)",
                                    value = state.startTime?.format(EditTimeFmt) ?: "Not set",
                                    onClick = { activeTimePicker = EditTimePickerTarget.START },
                                    modifier = Modifier.weight(1f),
                                )
                                EditPickerBox(
                                    label = "End Time (Block)",
                                    value = state.endTime?.format(EditTimeFmt) ?: "Not set",
                                    onClick = { activeTimePicker = EditTimePickerTarget.END },
                                    modifier = Modifier.weight(1f),
                                )
                            }

                            state.timeBlockError?.let { errorMsg ->
                                Text(
                                    text = errorMsg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }

                            EditPickerBox(
                                label = "Due Time (Determines Deadline)",
                                value = state.dueTime?.format(EditTimeFmt) ?: "All-day",
                                onClick = { activeTimePicker = EditTimePickerTarget.DUE },
                            )

                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 4.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                            )

                            RecurrenceConfigurationContent(
                                repeatEnabled = state.repeatEnabled,
                                frequency = state.recurrenceFrequency,
                                selectedWeekdays = state.selectedWeekdays,
                                dayOfMonth = state.dayOfMonth,
                                isLastDayOfMonth = state.isLastDayOfMonth,
                                onRepeatToggle = viewModel::setRepeatEnabled,
                                onSelectFrequency = viewModel::selectRecurrenceFrequency,
                                onToggleWeekday = viewModel::toggleWeekday,
                                onSelectDayOfMonth = viewModel::selectDayOfMonth,
                                onLastDayOfMonthToggle = viewModel::setLastDayOfMonth,
                            )

                            if (state.isRecurringOccurrence) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(vertical = 4.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                )
                                Text(
                                    text = "Apply Recurring Changes To",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                RecurringEditScope.entries.forEach { scope ->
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
                                            ) { viewModel.selectEditScope(scope) },
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        RadioButton(
                                            selected = state.editScope == scope,
                                            onClick = { viewModel.selectEditScope(scope) },
                                        )
                                        Text(
                                            text = scope.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                            }
                        }

                        // Local Reminder Section
                        DaymarkSectionCard {
                            LocalReminderConfigurationContent(
                                reminderEnabled = state.reminderEnabled,
                                selectedLeadTime = state.reminderLeadTime,
                                onReminderToggle = viewModel::setReminderEnabled,
                                onSelectLeadTime = viewModel::selectReminderLeadTime,
                                hasDueTime = state.dueTime != null,
                            )
                        }

                        // Actions
                        Column(verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
                            ) {
                                val cancelInteraction = remember { MutableInteractionSource() }
                                val saveInteraction = remember { MutableInteractionSource() }
                                OutlinedButton(
                                    onClick = handleExitRequest,
                                    interactionSource = cancelInteraction,
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = DaymarkSizes.ButtonHeight)
                                        .daymarkPressFeedback(cancelInteraction),
                                ) {
                                    Text("Cancel", style = MaterialTheme.typography.labelLarge)
                                }
                                Button(
                                    onClick = {
                                        focusManager.clearFocus(force = true)
                                        keyboardController?.hide()
                                        viewModel.saveTask()
                                    },
                                    enabled = !state.isSaving,
                                    interactionSource = saveInteraction,
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = DaymarkSizes.ButtonHeight)
                                        .daymarkPressFeedback(saveInteraction, enabled = !state.isSaving),
                                ) {
                                    Text(
                                        text = if (state.isSaving) "Saving..." else "Save Task",
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                }
                            }
                            val deleteInteraction = remember { MutableInteractionSource() }
                            OutlinedButton(
                                onClick = { showDeleteDialog = true },
                                interactionSource = deleteInteraction,
                                shape = CircleShape,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = DaymarkSizes.ButtonHeight)
                                    .daymarkPressFeedback(deleteInteraction),
                            ) {
                                Text(
                                    text = "Delete Task",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                        }
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        DaymarkDatePickerDialog(
            initialDate = state.dueDate,
            onDateSelected = viewModel::updateDueDate,
            onDismiss = { showDatePicker = false },
        )
    }

    activeTimePicker?.let { target ->
        androidx.compose.runtime.key(target) {
            when (target) {
                EditTimePickerTarget.START -> DaymarkTimePickerDialog(
                    title = "Select Start Time (Block)",
                    initialTime = state.startTime ?: LocalTime.of(9, 0),
                    onTimeSelected = { picked ->
                        if (activeTimePicker == EditTimePickerTarget.START) {
                            val shouldOpenEnd = state.endTime == null
                            viewModel.updateStartTime(picked)
                            activeTimePicker = if (shouldOpenEnd) EditTimePickerTarget.END else null
                        }
                    },
                    onClear = { viewModel.updateStartTime(null) },
                    onDismiss = { activeTimePicker = null },
                )
                EditTimePickerTarget.END -> {
                    val suggestedEnd = state.endTime
                        ?: state.startTime?.let { start ->
                            if (start.hour < 23) start.plusHours(1) else LocalTime.of(23, 59)
                        }
                        ?: LocalTime.of(10, 0)
                    DaymarkTimePickerDialog(
                        title = "Select End Time (Block)",
                        initialTime = suggestedEnd,
                        onTimeSelected = { picked ->
                            if (activeTimePicker == EditTimePickerTarget.END) {
                                viewModel.updateEndTime(picked)
                                activeTimePicker = null
                            }
                        },
                        onClear = { viewModel.updateEndTime(null) },
                        onDismiss = { activeTimePicker = null },
                    )
                }
                EditTimePickerTarget.DUE -> DaymarkTimePickerDialog(
                    title = "Select Due Time (Deadline)",
                    initialTime = state.dueTime ?: LocalTime.of(17, 0),
                    onTimeSelected = { picked ->
                        if (activeTimePicker == EditTimePickerTarget.DUE) {
                            viewModel.updateDueTime(picked)
                            activeTimePicker = null
                        }
                    },
                    onClear = { viewModel.updateDueTime(null) },
                    onDismiss = { activeTimePicker = null },
                )
            }
        }
    }

    com.daymark.app.presentation.components.DeleteConfirmModalHost(
        targetState = if (showDeleteDialog && !state.isRecurringOccurrence) Unit else null,
        title = "Delete task permanently?",
        message = { "\"${state.title}\" and its task history will be permanently removed from your local database." },
        onDismiss = { showDeleteDialog = false },
        onConfirm = {
            showDeleteDialog = false
            viewModel.deleteTask()
        },
    )

    com.daymark.app.presentation.components.RecurringDeleteConfirmModalHost(
        targetState = if (showDeleteDialog && state.isRecurringOccurrence) Unit else null,
        taskTitle = { state.title },
        onDismiss = { showDeleteDialog = false },
        onConfirmScope = { _, scope ->
            showDeleteDialog = false
            viewModel.deleteRecurringTask(scope)
        },
    )

    DaymarkAnimatedModal(
        visible = showDiscardDialog,
        onDismissRequest = { showDiscardDialog = false },
    ) {
        DaymarkModalScaffold(
            title = {
                Text(
                    text = "Discard unsaved changes?",
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            text = {
                Text(
                    text = "You have unsaved edits on this task. Leaving now will discard your changes.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text("Keep Editing")
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDiscardDialog = false
                        onBack()
                    },
                ) {
                    Text("Discard")
                }
            },
        )
    }
}

@Composable
private fun EditPickerBox(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Surface(
            shape = shape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                    onClick = onClick,
                ),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = value,
                    style = DaymarkMonoTextStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Icon(
                    imageVector = Icons.Outlined.Schedule,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}
