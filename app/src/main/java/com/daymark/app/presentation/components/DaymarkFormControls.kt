package com.daymark.app.presentation.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import com.daymark.app.presentation.motion.DaymarkExpandableSection
import com.daymark.app.presentation.motion.DaymarkMotionTokens
import com.daymark.app.presentation.motion.LocalReducedMotion
import com.daymark.app.presentation.motion.daymarkPointerHoverOverlay
import com.daymark.app.presentation.motion.daymarkPressFeedback
import com.daymark.app.presentation.motion.daymarkValidationShake
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.presentation.theme.DaymarkBorders
import com.daymark.app.presentation.theme.DaymarkMonoTextStyle
import com.daymark.app.presentation.theme.DaymarkRadii
import com.daymark.app.presentation.theme.DaymarkSpacing
import java.time.DayOfWeek

@Composable
fun DaymarkSectionCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(DaymarkSpacing.GutterMd),
            verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
            content = content,
        )
    }
}

@Composable
fun DaymarkTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String = "",
    required: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1,
    isError: Boolean = false,
    supportingText: String? = null,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = LocalReducedMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    var wasError by remember { mutableStateOf(false) }
    var errorShakeSignal by remember { mutableIntStateOf(0) }

    LaunchedEffect(isError, supportingText) {
        if (isError && (!wasError || supportingText != null)) {
            errorShakeSignal++
        }
        wasError = isError
    }

    val labelLiftDp by animateDpAsState(
        targetValue = if (isFocused && !reducedMotion) (-2).dp else 0.dp,
        animationSpec = DaymarkMotionTokens.specMicro(reducedMotion),
        label = "fieldLabelLift",
    )
    val labelColor by animateColorAsState(
        targetValue = when {
            isError -> MaterialTheme.colorScheme.error
            isFocused -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.onSurface
        },
        animationSpec = DaymarkMotionTokens.specSmall(reducedMotion),
        label = "fieldLabelColor",
    )
    val glowProgress by animateFloatAsState(
        targetValue = if (isFocused || isError) 1f else 0f,
        animationSpec = DaymarkMotionTokens.specStandard(reducedMotion),
        label = "fieldFocusGlow",
    )
    val glowColor = if (isError) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }
    val containerColor by animateColorAsState(
        targetValue = if (isFocused) {
            MaterialTheme.colorScheme.surfaceContainerLowest
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = DaymarkMotionTokens.specSmall(reducedMotion),
        label = "fieldContainerColor",
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.graphicsLayer {
                translationY = labelLiftDp.toPx()
            },
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = labelColor,
            )
            if (required) {
                Text(
                    text = " *",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            interactionSource = interactionSource,
            placeholder = {
                if (placeholder.isNotEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            singleLine = singleLine,
            minLines = minLines,
            isError = isError,
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = containerColor,
                unfocusedContainerColor = containerColor,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .daymarkValidationShake(errorShakeSignal)
                .drawBehind {
                    if (glowProgress > 0.01f) {
                        val expandPx = 2.5.dp.toPx() * glowProgress
                        val cornerPx = 18.dp.toPx()
                        drawRoundRect(
                            color = glowColor.copy(alpha = 0.14f * glowProgress),
                            topLeft = Offset(-expandPx, -expandPx),
                            size = Size(size.width + expandPx * 2f, size.height + expandPx * 2f),
                            cornerRadius = CornerRadius(cornerPx, cornerPx),
                            style = Stroke(width = 3.dp.toPx() * glowProgress),
                        )
                    }
                },
        )
        AnimatedVisibility(
            visible = !supportingText.isNullOrBlank(),
            enter = if (reducedMotion) {
                EnterTransition.None
            } else {
                expandVertically(DaymarkMotionTokens.specSmall(false)) +
                    fadeIn(DaymarkMotionTokens.specSmall(false))
            },
            exit = if (reducedMotion) {
                ExitTransition.None
            } else {
                shrinkVertically(DaymarkMotionTokens.specMicro(false)) +
                    fadeOut(DaymarkMotionTokens.specMicro(false))
            },
        ) {
            supportingText?.let { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isError) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(start = 16.dp, top = 2.dp),
                )
            }
        }
    }
}

@Composable
fun DaymarkToggleRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    leadingIcon: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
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
            if (leadingIcon != null) {
                leadingIcon()
            }
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

@Composable
fun MultiWeekdaySelector(
    selectedWeekdays: Set<DayOfWeek>,
    onToggleWeekday: (DayOfWeek) -> Unit,
    modifier: Modifier = Modifier,
) {
    val weekdays = listOf(
        DayOfWeek.MONDAY to "M",
        DayOfWeek.TUESDAY to "T",
        DayOfWeek.WEDNESDAY to "W",
        DayOfWeek.THURSDAY to "T",
        DayOfWeek.FRIDAY to "F",
        DayOfWeek.SATURDAY to "S",
        DayOfWeek.SUNDAY to "S",
    )
    val reducedMotion = LocalReducedMotion.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        weekdays.forEach { (day, label) ->
            val isSelected = day in selectedWeekdays
            val interactionSource = remember { MutableInteractionSource() }
            val containerColor by animateColorAsState(
                targetValue = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLow,
                animationSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                label = "weekdayBg_${day.name}",
            )
            val contentColor by animateColorAsState(
                targetValue = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                animationSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                label = "weekdayFg_${day.name}",
            )
            val shape = CircleShape
            Surface(
                shape = shape,
                color = containerColor,
                modifier = Modifier
                    .weight(1f)
                    .daymarkPressFeedback(
                        interactionSource = interactionSource,
                        pressedScale = DaymarkMotionTokens.BUTTON_PRESS_SCALE,
                    )
                    .daymarkPointerHoverOverlay(
                        interactionSource = interactionSource,
                        shape = shape,
                    )
                    .clickable(
                        interactionSource = interactionSource,
                        indication = LocalIndication.current,
                    ) { onToggleWeekday(day) },
            ) {
                Box(
                    modifier = Modifier.padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = contentColor,
                    )
                }
            }
        }
    }
}

@Composable
fun DaymarkSelectableChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = LocalReducedMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val chipColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLow,
        animationSpec = DaymarkMotionTokens.specSmall(reducedMotion),
        label = "chipBg_$label",
    )
    val labelColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        animationSpec = DaymarkMotionTokens.specSmall(reducedMotion),
        label = "chipFg_$label",
    )
    val shape = CircleShape
    Surface(
        shape = shape,
        color = chipColor,
        modifier = modifier
            .daymarkPressFeedback(
                interactionSource = interactionSource,
                pressedScale = DaymarkMotionTokens.BUTTON_PRESS_SCALE,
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
        Box(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = labelColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun RecurrenceConfigurationContent(
    repeatEnabled: Boolean,
    frequency: RecurrenceFrequency,
    selectedWeekdays: Set<DayOfWeek>,
    dayOfMonth: Int,
    isLastDayOfMonth: Boolean,
    onRepeatToggle: (Boolean) -> Unit,
    onSelectFrequency: (RecurrenceFrequency) -> Unit,
    onToggleWeekday: (DayOfWeek) -> Unit,
    onSelectDayOfMonth: (Int) -> Unit,
    onLastDayOfMonthToggle: (Boolean) -> Unit,
) {
    val reducedMotion = LocalReducedMotion.current
    DaymarkToggleRow(
        title = "Task Recurrence",
        subtitle = "Repeat Task / Recurring Task",
        checked = repeatEnabled,
        onCheckedChange = onRepeatToggle,
        leadingIcon = {
            Icon(
                imageVector = Icons.Outlined.Repeat,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
    )

    DaymarkExpandableSection(expanded = repeatEnabled) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Recurrence Frequency",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(
                    RecurrenceFrequency.DAILY to "Daily",
                    RecurrenceFrequency.WEEKLY to "Weekly",
                    RecurrenceFrequency.MONTHLY to "Monthly",
                ).forEach { (freq, label) ->
                    DaymarkSelectableChip(
                        label = label,
                        selected = frequency == freq,
                        onClick = { onSelectFrequency(freq) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            AnimatedContent(
                targetState = frequency,
                transitionSpec = {
                    if (reducedMotion) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        fadeIn(DaymarkMotionTokens.specStandard(false)) togetherWith
                            fadeOut(DaymarkMotionTokens.specSmall(false))
                    }
                },
                label = "recurrenceFrequencyContent",
            ) { activeFrequency ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (activeFrequency) {
                        RecurrenceFrequency.DAILY -> {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                            ) {
                                Text(
                                    text = "Repeats every day. Each occurrence retains its own independent completion and reminder state.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(10.dp),
                                )
                            }
                        }
                        RecurrenceFrequency.WEEKLY -> {
                            Text(
                                text = "Repeat on Weekdays (Select one or more)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            MultiWeekdaySelector(
                                selectedWeekdays = selectedWeekdays,
                                onToggleWeekday = onToggleWeekday,
                            )
                            Text(
                                text = "Each weekly occurrence keeps its own completion and reminder state.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        RecurrenceFrequency.MONTHLY -> {
                            DaymarkToggleRow(
                                title = "Last day of month",
                                subtitle = "Automatically adjusts for 28, 29, 30, or 31-day months",
                                checked = isLastDayOfMonth,
                                onCheckedChange = onLastDayOfMonthToggle,
                            )
                            DaymarkExpandableSection(expanded = !isLastDayOfMonth) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "Day of Month (1–31)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            val minusInteraction = remember { MutableInteractionSource() }
                                            IconButton(
                                                onClick = { onSelectDayOfMonth((dayOfMonth - 1).coerceAtLeast(1)) },
                                                interactionSource = minusInteraction,
                                                modifier = Modifier
                                                    .size(32.dp)
                                                    .daymarkPressFeedback(
                                                        interactionSource = minusInteraction,
                                                        pressedScale = DaymarkMotionTokens.ICON_PRESS_SCALE,
                                                    ),
                                            ) {
                                                Icon(Icons.Outlined.Remove, contentDescription = "Decrease day")
                                            }
                                            AnimatedContent(
                                                targetState = dayOfMonth,
                                                transitionSpec = {
                                                    if (reducedMotion) {
                                                        EnterTransition.None togetherWith ExitTransition.None
                                                    } else {
                                                        fadeIn(DaymarkMotionTokens.specMicro(false)) togetherWith
                                                            fadeOut(DaymarkMotionTokens.specMicro(false))
                                                    }
                                                },
                                                label = "monthlyDayText",
                                            ) { dom ->
                                                Text(
                                                    text = "Day $dom",
                                                    style = DaymarkMonoTextStyle,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                )
                                            }
                                            val plusInteraction = remember { MutableInteractionSource() }
                                            IconButton(
                                                onClick = { onSelectDayOfMonth((dayOfMonth + 1).coerceAtMost(31)) },
                                                interactionSource = plusInteraction,
                                                modifier = Modifier
                                                    .size(32.dp)
                                                    .daymarkPressFeedback(
                                                        interactionSource = plusInteraction,
                                                        pressedScale = DaymarkMotionTokens.ICON_PRESS_SCALE,
                                                    ),
                                            ) {
                                                Icon(Icons.Outlined.Add, contentDescription = "Increase day")
                                            }
                                        }
                                    }
                                    Text(
                                        text = "Months with fewer days than $dayOfMonth clamp to the last day of that month.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        RecurrenceFrequency.NONE -> Unit
                    }
                }
            }
        }
    }
}

@Composable
fun LocalReminderConfigurationContent(
    reminderEnabled: Boolean,
    selectedLeadTime: ReminderLeadTime,
    onReminderToggle: (Boolean) -> Unit,
    onSelectLeadTime: (ReminderLeadTime) -> Unit,
    hasDueTime: Boolean = true,
) {
    val reducedMotion = LocalReducedMotion.current
    DaymarkToggleRow(
        title = "Local Reminder",
        subtitle = "On-device Android notification",
        checked = reminderEnabled,
        onCheckedChange = onReminderToggle,
        leadingIcon = {
            Icon(
                imageVector = Icons.Outlined.NotificationsActive,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
    )

    DaymarkExpandableSection(expanded = reminderEnabled) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            Text(
                text = "Trigger When",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    ReminderLeadTime.FIFTEEN_MINUTES,
                    ReminderLeadTime.THIRTY_MINUTES,
                    ReminderLeadTime.AT_DUE_TIME,
                    ReminderLeadTime.ONE_HOUR,
                    ReminderLeadTime.MORNING_OF,
                ).forEach { leadTime ->
                    val selected = selectedLeadTime == leadTime
                    val interactionSource = remember { MutableInteractionSource() }
                    val bgColor by animateColorAsState(
                        targetValue = if (selected) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainerLowest,
                        animationSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                        label = "leadBg_${leadTime.name}",
                    )
                    val borderColor by animateColorAsState(
                        targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        animationSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                        label = "leadBorder_${leadTime.name}",
                    )
                    val shape = RoundedCornerShape(12.dp)
                    Surface(
                        shape = shape,
                        color = bgColor,
                        border = BorderStroke(if (selected) 2.dp else 1.dp, borderColor),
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
                            ) { onSelectLeadTime(leadTime) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = leadTime.label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            AnimatedVisibility(
                                visible = selected,
                                enter = if (reducedMotion) {
                                    EnterTransition.None
                                } else {
                                    fadeIn(DaymarkMotionTokens.specSmall(false)) +
                                        scaleIn(initialScale = 0.8f, animationSpec = DaymarkMotionTokens.specSmall(false))
                                },
                                exit = if (reducedMotion) {
                                    ExitTransition.None
                                } else {
                                    fadeOut(DaymarkMotionTokens.specMicro(false)) +
                                        scaleOut(targetScale = 0.8f, animationSpec = DaymarkMotionTokens.specMicro(false))
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = "Selected",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (!hasDueTime && selectedLeadTime != ReminderLeadTime.MORNING_OF && selectedLeadTime != ReminderLeadTime.NONE) {
                Text(
                    text = "Set a Due Time in Schedule to fire this alert relative to deadline, or choose Morning of due date (08:30).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
