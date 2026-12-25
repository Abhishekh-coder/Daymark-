package com.daymark.app.presentation.screens.addtask

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.presentation.components.DaymarkDatePickerDialog
import com.daymark.app.presentation.components.DaymarkSectionCard
import com.daymark.app.presentation.components.DaymarkSelectableChip
import com.daymark.app.presentation.components.DaymarkTextField
import com.daymark.app.presentation.components.DaymarkTimePickerDialog
import com.daymark.app.presentation.components.EisenhowerPrioritySelector
import com.daymark.app.presentation.components.LocalReminderConfigurationContent
import com.daymark.app.presentation.components.PriorityBadge
import com.daymark.app.presentation.components.RecurrenceConfigurationContent
import com.daymark.app.presentation.motion.DaymarkExpandableSection
import com.daymark.app.presentation.motion.DaymarkMotionTokens
import com.daymark.app.presentation.motion.LocalReducedMotion
import com.daymark.app.presentation.motion.daymarkPressFeedback
import kotlinx.coroutines.delay
import com.daymark.app.presentation.theme.DaymarkMonoTextStyle
import com.daymark.app.presentation.theme.DaymarkSpacing
import com.daymark.app.presentation.theme.rememberDaymarkLayoutSpec
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private val BulkDateFormat = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy")
private val BulkTimeFormat = DateTimeFormatter.ofPattern("HH:mm")

@Composable
fun AddTaskModeToggle(
    selectedMode: AddTaskMode,
    onSelectMode: (AddTaskMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = LocalReducedMotion.current
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            AddTaskMode.entries.forEach { mode ->
                val isSelected = mode == selectedMode
                val interaction = remember { MutableInteractionSource() }
                val pillColor by animateColorAsState(
                    targetValue = if (isSelected) {
                        MaterialTheme.colorScheme.surfaceContainerLowest
                    } else {
                        androidx.compose.ui.graphics.Color.Transparent
                    },
                    animationSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                    label = "addModePillColor_${mode.name}",
                )
                val labelColor by animateColorAsState(
                    targetValue = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    animationSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                    label = "addModeLabelColor_${mode.name}",
                )
                Surface(
                    shape = CircleShape,
                    color = pillColor,
                    shadowElevation = if (isSelected) 2.dp else 0.dp,
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .daymarkPressFeedback(interaction, pressedScale = DaymarkMotionTokens.BUTTON_PRESS_SCALE)
                        .semantics { selected = isSelected }
                        .clickable(
                            interactionSource = interaction,
                            indication = LocalIndication.current,
                        ) { onSelectMode(mode) },
                ) {
                    Text(
                        text = mode.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = labelColor,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun BulkAddStageIndicator(
    currentStage: BulkAddStage,
    onStageClick: (BulkAddStage) -> Unit,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = LocalReducedMotion.current
    val targetProgress = (currentStage.index + 1) / BulkAddStage.entries.size.toFloat()
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = DaymarkMotionTokens.specStandard(reducedMotion),
        label = "bulkStageProgress",
    )
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LinearProgressIndicator(
            progress = { animatedProgress },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceContainerLow,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            BulkAddStage.entries.forEach { stage ->
                val isCurrent = stage == currentStage
                val isCompleted = stage.index < currentStage.index
                Surface(
                    shape = CircleShape,
                    color = when {
                        isCurrent -> MaterialTheme.colorScheme.primary
                        isCompleted -> MaterialTheme.colorScheme.primaryContainer
                        else -> MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    modifier = Modifier
                        .weight(1f)
                        .semantics(mergeDescendants = true) {
                            selected = isCurrent
                            contentDescription = "Bulk step ${stage.index + 1} of 3: ${stage.shortTitle}"
                        }
                        .clickable { onStageClick(stage) },
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isCurrent -> MaterialTheme.colorScheme.onPrimary
                                        isCompleted -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.surfaceContainerHigh
                                    }
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isCompleted) {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(14.dp),
                                )
                            } else {
                                Text(
                                    text = "${stage.index + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isCurrent) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                        Text(
                            text = stage.shortTitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = when {
                                isCurrent -> MaterialTheme.colorScheme.onPrimary
                                isCompleted -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        Text(
            text = currentStage.heading,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
fun BulkAddBody(
    bulkState: BulkAddUiState,
    today: LocalDate,
    onRawInputChange: (String) -> Unit,
    onSelectSharedPriority: (EisenhowerPriority) -> Unit,
    onSelectSharedDueDate: (LocalDate) -> Unit,
    onSelectSharedDueTime: (LocalTime?) -> Unit,
    onSharedRepeatToggle: (Boolean) -> Unit,
    onSelectSharedFrequency: (RecurrenceFrequency) -> Unit,
    onToggleSharedWeekday: (DayOfWeek) -> Unit,
    onSelectSharedDayOfMonth: (Int) -> Unit,
    onSharedLastDayToggle: (Boolean) -> Unit,
    onSharedReminderToggle: (Boolean) -> Unit,
    onSelectSharedLeadTime: (ReminderLeadTime) -> Unit,
    onEditItemTitle: (String, String) -> Unit,
    onEditItemDescription: (String, String) -> Unit,
    onRemoveItem: (String) -> Unit,
    onToggleItemExpanded: (String) -> Unit,
    onSetItemPriorityOverride: (String, EisenhowerPriority?) -> Unit,
    onSetItemDueDateOverride: (String, LocalDate?) -> Unit,
    onSetItemDueTimeOverride: (String, LocalTime?, Boolean) -> Unit,
    onSetItemRecurrenceOverride: (String, RecurrenceFrequency?) -> Unit,
    onToggleItemWeekdayOverride: (String, DayOfWeek) -> Unit,
    onSetItemDayOfMonthOverride: (String, Int) -> Unit,
    onSetItemLastDayOverride: (String, Boolean) -> Unit,
    onClearItemOverrides: (String) -> Unit,
    onSetItemReminderOverride: (String, ReminderLeadTime?) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (bulkState.currentStage) {
        BulkAddStage.ENTER_TASKS -> BulkEnterTasksStage(
            rawInput = bulkState.rawMultilineInput,
            validCount = bulkState.parsedLineCount,
            errorMessage = bulkState.stageError,
            onRawInputChange = onRawInputChange,
            modifier = modifier,
        )

        BulkAddStage.DEFAULTS -> BulkSharedDefaultsStage(
            state = bulkState,
            today = today,
            onSelectPriority = onSelectSharedPriority,
            onSelectDueDate = onSelectSharedDueDate,
            onSelectDueTime = onSelectSharedDueTime,
            onRepeatToggle = onSharedRepeatToggle,
            onSelectFrequency = onSelectSharedFrequency,
            onToggleWeekday = onToggleSharedWeekday,
            onSelectDayOfMonth = onSelectSharedDayOfMonth,
            onLastDayToggle = onSharedLastDayToggle,
            onReminderToggle = onSharedReminderToggle,
            onSelectLeadTime = onSelectSharedLeadTime,
            modifier = modifier,
        )

        BulkAddStage.REVIEW -> BulkReviewStage(
            state = bulkState,
            today = today,
            onEditTitle = onEditItemTitle,
            onEditDescription = onEditItemDescription,
            onRemove = onRemoveItem,
            onToggleExpanded = onToggleItemExpanded,
            onSetPriorityOverride = onSetItemPriorityOverride,
            onSetDueDateOverride = onSetItemDueDateOverride,
            onSetDueTimeOverride = onSetItemDueTimeOverride,
            onSetRecurrenceOverride = onSetItemRecurrenceOverride,
            onToggleWeekdayOverride = onToggleItemWeekdayOverride,
            onSetDayOfMonthOverride = onSetItemDayOfMonthOverride,
            onSetLastDayOverride = onSetItemLastDayOverride,
            onClearOverrides = onClearItemOverrides,
            onSetReminderOverride = onSetItemReminderOverride,
            modifier = modifier,
        )
    }
}

@Composable
private fun BulkEnterTasksStage(
    rawInput: String,
    validCount: Int,
    errorMessage: String?,
    onRawInputChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val layoutSpec = rememberDaymarkLayoutSpec()
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                horizontal = layoutSpec.horizontalGutter,
                vertical = DaymarkSpacing.GutterMd,
            ),
        verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterMd),
    ) {
        DaymarkSectionCard {
            Text(
                text = "Enter one task per line. Blank lines are ignored and duplicate titles are kept as separate tasks.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Optional description: Title | Description",
                style = DaymarkMonoTextStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = rawInput,
                onValueChange = onRawInputChange,
                label = { Text("Task list") },
                placeholder = { Text("Review notes\nSubmit lab | Include PDF\nBuy groceries") },
                minLines = 6,
                maxLines = 14,
                isError = errorMessage != null,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val reducedMotion = LocalReducedMotion.current
                val pillContainerColor by animateColorAsState(
                    targetValue = if (validCount > MAX_BULK_TASKS) {
                        MaterialTheme.colorScheme.errorContainer
                    } else if (validCount > 0) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    animationSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                    label = "bulkCountPillColor",
                )
                val pillTextColor by animateColorAsState(
                    targetValue = when {
                        validCount > MAX_BULK_TASKS -> MaterialTheme.colorScheme.error
                        validCount > 0 -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    animationSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                    label = "bulkCountTextColor",
                )
                val pillPulse = remember { Animatable(1f) }
                LaunchedEffect(validCount, reducedMotion) {
                    if (!reducedMotion && validCount > 0) {
                        pillPulse.snapTo(1.06f)
                        pillPulse.animateTo(
                            targetValue = 1f,
                            animationSpec = spring(
                                dampingRatio = 0.65f,
                                stiffness = Spring.StiffnessMedium,
                            ),
                        )
                    } else {
                        pillPulse.snapTo(1f)
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = pillContainerColor,
                    modifier = Modifier.graphicsLayer {
                        val s = pillPulse.value
                        scaleX = s
                        scaleY = s
                    },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AnimatedContent(
                            targetState = validCount,
                            transitionSpec = {
                                if (reducedMotion) {
                                    EnterTransition.None togetherWith ExitTransition.None
                                } else {
                                    (slideInVertically(DaymarkMotionTokens.specMicro(false)) { -it / 2 } +
                                        fadeIn(DaymarkMotionTokens.specMicro(false))) togetherWith
                                        (slideOutVertically(DaymarkMotionTokens.specMicro(false)) { it / 2 } +
                                            fadeOut(DaymarkMotionTokens.specMicro(false)))
                                }
                            },
                            label = "bulkCountTicker",
                        ) { count ->
                            Text(
                                text = "$count",
                                style = DaymarkMonoTextStyle,
                                color = pillTextColor,
                            )
                        }
                        Text(
                            text = " / $MAX_BULK_TASKS tasks",
                            style = DaymarkMonoTextStyle,
                            color = pillTextColor,
                        )
                    }
                }
                if (rawInput.isNotEmpty()) {
                    TextButton(onClick = { onRawInputChange("") }) {
                        Text("Clear")
                    }
                }
            }
            if (errorMessage != null) {
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BulkSharedDefaultsStage(
    state: BulkAddUiState,
    today: LocalDate,
    onSelectPriority: (EisenhowerPriority) -> Unit,
    onSelectDueDate: (LocalDate) -> Unit,
    onSelectDueTime: (LocalTime?) -> Unit,
    onRepeatToggle: (Boolean) -> Unit,
    onSelectFrequency: (RecurrenceFrequency) -> Unit,
    onToggleWeekday: (DayOfWeek) -> Unit,
    onSelectDayOfMonth: (Int) -> Unit,
    onLastDayToggle: (Boolean) -> Unit,
    onReminderToggle: (Boolean) -> Unit,
    onSelectLeadTime: (ReminderLeadTime) -> Unit,
    modifier: Modifier = Modifier,
) {
    val layoutSpec = rememberDaymarkLayoutSpec()
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    if (showDatePicker) {
        DaymarkDatePickerDialog(
            initialDate = state.sharedDueDate ?: today,
            onDismiss = { showDatePicker = false },
            onDateSelected = { picked ->
                onSelectDueDate(picked)
                showDatePicker = false
            },
        )
    }

    if (showTimePicker) {
        DaymarkTimePickerDialog(
            title = "Shared Due Time",
            initialTime = state.sharedDueTime ?: LocalTime.of(17, 0),
            onDismiss = { showTimePicker = false },
            onTimeSelected = { picked ->
                onSelectDueTime(picked)
                showTimePicker = false
            },
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                horizontal = layoutSpec.horizontalGutter,
                vertical = DaymarkSpacing.GutterMd,
            ),
        verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterMd),
    ) {
        if (state.stageError != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = state.stageError,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        DaymarkSectionCard {
            Text(
                text = "Shared Priority (required unless overridden per task)",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            EisenhowerPrioritySelector(
                selectedPriority = state.sharedPriority,
                onPrioritySelected = onSelectPriority,
            )
            if (state.sharedPriority == null) {
                Text(
                    text = "Tap a priority above to confirm your shared default.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            } else {
                Text(
                    text = "Selected default: ${state.sharedPriority.label}",
                    style = DaymarkMonoTextStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        DaymarkSectionCard {
            Text(
                text = "Shared Due Date & Time",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DaymarkSelectableChip(
                    label = "Today",
                    selected = state.sharedDueDate == today,
                    onClick = { onSelectDueDate(today) },
                )
                DaymarkSelectableChip(
                    label = "Tomorrow",
                    selected = state.sharedDueDate == today.plusDays(1),
                    onClick = { onSelectDueDate(today.plusDays(1)) },
                )
                DaymarkSelectableChip(
                    label = "Pick Date",
                    selected = state.sharedDueDate != null &&
                        state.sharedDueDate != today &&
                        state.sharedDueDate != today.plusDays(1),
                    onClick = { showDatePicker = true },
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showDatePicker = true }
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CalendarToday,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = state.sharedDueDate?.format(BulkDateFormat) ?: "No shared date selected",
                        style = DaymarkMonoTextStyle,
                        color = if (state.sharedDueDate != null) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = state.sharedDueTime?.format(BulkTimeFormat) ?: "All-day (no specific time)",
                        style = DaymarkMonoTextStyle,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Row {
                    if (state.sharedDueTime != null) {
                        TextButton(onClick = { onSelectDueTime(null) }) {
                            Text("All-day")
                        }
                    }
                    TextButton(onClick = { showTimePicker = true }) {
                        Text(if (state.sharedDueTime == null) "Set Time" else "Change")
                    }
                }
            }
        }

        DaymarkSectionCard {
            RecurrenceConfigurationContent(
                repeatEnabled = state.sharedRepeatEnabled,
                frequency = state.sharedRecurrenceFrequency,
                selectedWeekdays = state.sharedSelectedWeekdays,
                dayOfMonth = state.sharedDayOfMonth,
                isLastDayOfMonth = state.sharedIsLastDayOfMonth,
                onRepeatToggle = onRepeatToggle,
                onSelectFrequency = onSelectFrequency,
                onToggleWeekday = onToggleWeekday,
                onSelectDayOfMonth = onSelectDayOfMonth,
                onLastDayOfMonthToggle = onLastDayToggle,
            )
        }

        DaymarkSectionCard {
            LocalReminderConfigurationContent(
                reminderEnabled = state.sharedReminderEnabled,
                selectedLeadTime = state.sharedReminderLeadTime,
                onReminderToggle = onReminderToggle,
                onSelectLeadTime = onSelectLeadTime,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BulkReviewStage(
    state: BulkAddUiState,
    today: LocalDate,
    onEditTitle: (String, String) -> Unit,
    onEditDescription: (String, String) -> Unit,
    onRemove: (String) -> Unit,
    onToggleExpanded: (String) -> Unit,
    onSetPriorityOverride: (String, EisenhowerPriority?) -> Unit,
    onSetDueDateOverride: (String, LocalDate?) -> Unit,
    onSetDueTimeOverride: (String, LocalTime?, Boolean) -> Unit,
    onSetRecurrenceOverride: (String, RecurrenceFrequency?) -> Unit,
    onToggleWeekdayOverride: (String, DayOfWeek) -> Unit,
    onSetDayOfMonthOverride: (String, Int) -> Unit,
    onSetLastDayOverride: (String, Boolean) -> Unit,
    onClearOverrides: (String) -> Unit,
    onSetReminderOverride: (String, ReminderLeadTime?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val layoutSpec = rememberDaymarkLayoutSpec()
    val reducedMotion = LocalReducedMotion.current
    val hasAnyExpanded = state.items.any { it.isExpanded }
    var datePickerItemId by remember { mutableStateOf<String?>(null) }
    var timePickerItemId by remember { mutableStateOf<String?>(null) }

    datePickerItemId?.let { targetId ->
        val item = state.items.firstOrNull { it.id == targetId }
        DaymarkDatePickerDialog(
            initialDate = item?.dueDateOverride ?: state.sharedDueDate ?: today,
            onDismiss = { datePickerItemId = null },
            onDateSelected = { picked ->
                onSetDueDateOverride(targetId, picked)
                datePickerItemId = null
            },
        )
    }

    timePickerItemId?.let { targetId ->
        val item = state.items.firstOrNull { it.id == targetId }
        DaymarkTimePickerDialog(
            title = "Task Due Time",
            initialTime = item?.dueTimeOverride ?: state.sharedDueTime ?: LocalTime.of(17, 0),
            onDismiss = { timePickerItemId = null },
            onTimeSelected = { picked ->
                onSetDueTimeOverride(targetId, picked, false)
                timePickerItemId = null
            },
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            horizontal = layoutSpec.horizontalGutter,
            vertical = DaymarkSpacing.GutterMd,
        ),
        verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
    ) {
        if (state.stageError != null) {
            item(key = "bulk-review-error") {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = state.stageError,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }

        if (state.items.isEmpty()) {
            item(key = "bulk-review-empty") {
                DaymarkSectionCard {
                    Text(
                        text = "No tasks remaining in batch",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Go back to Enter Task List to add tasks.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            itemsIndexed(state.items, key = { _, item -> item.id }) { idx, item ->
                val effectivePriority = item.priorityOverride ?: state.sharedPriority
                val effectiveDate = item.dueDateOverride ?: state.sharedDueDate
                val effectiveTime = when {
                    item.forceAllDayOverride -> null
                    item.dueTimeOverride != null -> item.dueTimeOverride
                    else -> state.sharedDueTime
                }
                val effectiveFreq = item.recurrenceFrequencyOverride
                    ?: if (state.sharedRepeatEnabled) state.sharedRecurrenceFrequency else RecurrenceFrequency.NONE
                val effectiveWeekdays = item.selectedWeekdaysOverride ?: state.sharedSelectedWeekdays
                val effectiveDayOfMonth = item.dayOfMonthOverride ?: state.sharedDayOfMonth
                val effectiveLastDay = item.isLastDayOfMonthOverride ?: state.sharedIsLastDayOfMonth
                val effectiveRecurrenceLabel = formatEffectiveRecurrenceLabel(
                    frequency = effectiveFreq,
                    weekdays = effectiveWeekdays,
                    dayOfMonth = effectiveDayOfMonth,
                    isLastDayOfMonth = effectiveLastDay,
                )
                val effectiveReminder = item.reminderLeadTimeOverride
                    ?: if (state.sharedReminderEnabled) state.sharedReminderLeadTime else ReminderLeadTime.NONE

                val entranceProgress = remember(item.id, reducedMotion) {
                    Animatable(if (reducedMotion) 1f else 0f)
                }
                LaunchedEffect(item.id, reducedMotion) {
                    if (!reducedMotion && entranceProgress.value < 1f) {
                        delay((idx.coerceAtMost(6) * 35).toLong())
                        entranceProgress.animateTo(
                            targetValue = 1f,
                            animationSpec = DaymarkMotionTokens.specEnter(false, DaymarkMotionTokens.DURATION_STANDARD),
                        )
                    } else if (reducedMotion) {
                        entranceProgress.snapTo(1f)
                    }
                }
                val stackScale by animateFloatAsState(
                    targetValue = if (!reducedMotion && hasAnyExpanded && !item.isExpanded) 0.985f else 1f,
                    animationSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                    label = "bulkStackScale_${item.id}",
                )
                val chevronRotation by animateFloatAsState(
                    targetValue = if (item.isExpanded) 180f else 0f,
                    animationSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                    label = "bulkChevron_${item.id}",
                )
                val overridePillBg by animateColorAsState(
                    targetValue = if (item.hasAnyOverride) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    animationSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                    label = "bulkOverrideBg_${item.id}",
                )
                val overridePillText by animateColorAsState(
                    targetValue = if (item.hasAnyOverride) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    animationSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                    label = "bulkOverrideText_${item.id}",
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateItem(
                            fadeInSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                            placementSpec = DaymarkMotionTokens.springItemPlacement(reducedMotion),
                            fadeOutSpec = DaymarkMotionTokens.specExit(reducedMotion),
                        )
                        .graphicsLayer {
                            val enter = entranceProgress.value
                            val enterScale = 0.96f + 0.04f * enter
                            val combinedScale = enterScale * stackScale
                            alpha = enter
                            translationY = (1f - enter) * 14.dp.toPx()
                            scaleX = combinedScale
                            scaleY = combinedScale
                        },
                ) {
                    DaymarkSectionCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Task ${idx + 1}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Surface(
                                    shape = CircleShape,
                                    color = overridePillBg,
                                ) {
                                    AnimatedContent(
                                        targetState = item.hasAnyOverride,
                                        transitionSpec = {
                                            if (reducedMotion) {
                                                EnterTransition.None togetherWith ExitTransition.None
                                            } else {
                                                fadeIn(DaymarkMotionTokens.specMicro(false)) togetherWith
                                                    fadeOut(DaymarkMotionTokens.specMicro(false))
                                            }
                                        },
                                        label = "bulkOverrideLabel_${item.id}",
                                    ) { hasOverride ->
                                        Text(
                                            text = if (hasOverride) "Override" else "Default",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = overridePillText,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val expandInteraction = remember { MutableInteractionSource() }
                                val removeInteraction = remember { MutableInteractionSource() }
                                IconButton(
                                    onClick = { onToggleExpanded(item.id) },
                                    interactionSource = expandInteraction,
                                    modifier = Modifier
                                        .size(36.dp)
                                        .daymarkPressFeedback(expandInteraction, pressedScale = DaymarkMotionTokens.ICON_PRESS_SCALE),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ExpandMore,
                                        contentDescription = if (item.isExpanded) "Hide overrides" else "Edit overrides",
                                        modifier = Modifier.graphicsLayer {
                                            rotationZ = chevronRotation
                                        },
                                    )
                                }
                                IconButton(
                                    onClick = { onRemove(item.id) },
                                    interactionSource = removeInteraction,
                                    modifier = Modifier
                                        .size(36.dp)
                                        .daymarkPressFeedback(removeInteraction, pressedScale = DaymarkMotionTokens.ICON_PRESS_SCALE),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Delete,
                                        contentDescription = "Remove ${item.title}",
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }

                        DaymarkTextField(
                            value = item.title,
                            onValueChange = { onEditTitle(item.id, it) },
                            label = "Title",
                            placeholder = "Task title",
                        )
                        DaymarkTextField(
                            value = item.description,
                            onValueChange = { onEditDescription(item.id, it) },
                            label = "Description (optional)",
                            placeholder = "Optional details",
                        )

                        // Compact effective summary badges
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (effectivePriority != null) {
                                PriorityBadge(priority = effectivePriority)
                            }
                            Text(
                                text = buildString {
                                    append(effectiveDate?.format(DateTimeFormatter.ofPattern("MMM d")) ?: "No date")
                                    append(" · ")
                                    append(effectiveTime?.format(BulkTimeFormat) ?: "All-day")
                                    append(" · ")
                                    append(effectiveRecurrenceLabel)
                                    if (effectiveReminder != ReminderLeadTime.NONE) {
                                        append(" · Reminder")
                                    }
                                },
                                style = DaymarkMonoTextStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        if (item.validationError != null) {
                            Text(
                                text = item.validationError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }

                        DaymarkExpandableSection(expanded = item.isExpanded) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                                Text(
                                    text = "Per-task overrides (optional)",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                EisenhowerPrioritySelector(
                                    selectedPriority = effectivePriority,
                                    onPrioritySelected = { onSetPriorityOverride(item.id, it) },
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = { datePickerItemId = item.id },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text(
                                            text = item.dueDateOverride?.format(DateTimeFormatter.ofPattern("MMM d")) ?: "Date",
                                            maxLines = 1,
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = { timePickerItemId = item.id },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text(
                                            text = when {
                                                item.forceAllDayOverride -> "All-day"
                                                item.dueTimeOverride != null -> item.dueTimeOverride.format(BulkTimeFormat)
                                                else -> "Time"
                                            },
                                            maxLines = 1,
                                        )
                                    }
                                }
                                RecurrenceConfigurationContent(
                                    repeatEnabled = effectiveFreq != RecurrenceFrequency.NONE,
                                    frequency = effectiveFreq,
                                    selectedWeekdays = effectiveWeekdays,
                                    dayOfMonth = effectiveDayOfMonth,
                                    isLastDayOfMonth = effectiveLastDay,
                                    onRepeatToggle = { enabled ->
                                        onSetRecurrenceOverride(
                                            item.id,
                                            if (enabled) RecurrenceFrequency.DAILY else RecurrenceFrequency.NONE,
                                        )
                                    },
                                    onSelectFrequency = { onSetRecurrenceOverride(item.id, it) },
                                    onToggleWeekday = { onToggleWeekdayOverride(item.id, it) },
                                    onSelectDayOfMonth = { onSetDayOfMonthOverride(item.id, it) },
                                    onLastDayOfMonthToggle = { onSetLastDayOverride(item.id, it) },
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    listOf(
                                        ReminderLeadTime.NONE to "Off",
                                        ReminderLeadTime.FIFTEEN_MINUTES to "15m",
                                        ReminderLeadTime.ONE_HOUR to "1h",
                                    ).forEach { (lead, label) ->
                                        DaymarkSelectableChip(
                                            label = label,
                                            selected = effectiveReminder == lead,
                                            onClick = { onSetReminderOverride(item.id, lead) },
                                        )
                                    }
                                }
                                if (item.hasAnyOverride) {
                                    TextButton(onClick = { onClearOverrides(item.id) }) {
                                        Text("Reset to shared defaults")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BulkAddBottomBar(
    bulkState: BulkAddUiState,
    onBack: () -> Unit,
    onCancel: () -> Unit,
    onNext: () -> Unit,
    onCreateBatch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val layoutSpec = rememberDaymarkLayoutSpec()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = layoutSpec.horizontalGutter, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
    ) {
        val secondaryInteraction = remember { MutableInteractionSource() }
        val primaryInteraction = remember { MutableInteractionSource() }

        OutlinedButton(
            onClick = if (bulkState.currentStage.index > 0) onBack else onCancel,
            enabled = !bulkState.isSaving,
            interactionSource = secondaryInteraction,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .daymarkPressFeedback(secondaryInteraction, enabled = !bulkState.isSaving),
        ) {
            Text(
                text = if (bulkState.currentStage.index > 0) "Back" else "Cancel",
                style = MaterialTheme.typography.labelLarge,
            )
        }

        if (bulkState.currentStage != BulkAddStage.REVIEW) {
            Button(
                onClick = onNext,
                enabled = !bulkState.isSaving,
                interactionSource = primaryInteraction,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .daymarkPressFeedback(primaryInteraction),
            ) {
                Text("Next", style = MaterialTheme.typography.labelLarge)
            }
        } else {
            val count = bulkState.items.size
            val buttonLabel = when {
                bulkState.isSaving -> "Creating..."
                count == 1 -> "Create 1 Task"
                else -> "Create $count Tasks"
            }
            Button(
                onClick = onCreateBatch,
                enabled = !bulkState.isSaving && count > 0,
                interactionSource = primaryInteraction,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .daymarkPressFeedback(primaryInteraction, enabled = !bulkState.isSaving && count > 0),
            ) {
                Text(
                    text = buttonLabel,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
