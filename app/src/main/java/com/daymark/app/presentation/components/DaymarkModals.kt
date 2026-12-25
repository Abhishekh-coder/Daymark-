package com.daymark.app.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EventRepeat
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.daymark.app.domain.model.RecurringDeleteScope
import com.daymark.app.domain.model.TaskItem
import com.daymark.app.presentation.motion.DaymarkAnimatedModalHost
import com.daymark.app.presentation.motion.DaymarkModalScaffold
import com.daymark.app.presentation.motion.DaymarkMotionTokens
import com.daymark.app.presentation.motion.daymarkPointerHoverOverlay
import com.daymark.app.presentation.motion.daymarkPressFeedback
import com.daymark.app.presentation.theme.DaymarkMonoTextStyle
import com.daymark.app.presentation.theme.DaymarkSpacing
import com.daymark.app.presentation.theme.LocalDaymarkColors
import java.time.format.DateTimeFormatter

private val DetailDateFormatter = DateTimeFormatter.ofPattern("MMM d")
private val DetailTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

@Composable
fun TaskActionsModalHost(
    task: TaskItem?,
    onDismiss: () -> Unit,
    onMarkComplete: (TaskItem) -> Unit,
    onEdit: (TaskItem) -> Unit,
    onReschedule: (TaskItem) -> Unit,
    onArchive: (TaskItem) -> Unit,
    onDelete: (TaskItem) -> Unit,
) {
    val semantic = LocalDaymarkColors.current
    DaymarkAnimatedModalHost(
        targetState = task,
        onDismissRequest = onDismiss,
    ) { activeTask ->
        DaymarkModalScaffold(
            title = {
                Text(
                    text = activeTask.title,
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                    ActionMenuItem(
                        icon = Icons.Outlined.CheckCircle,
                        label = if (activeTask.section == com.daymark.app.domain.model.TaskSection.COMPLETED) {
                            "Restore to Incomplete"
                        } else {
                            "Mark Complete"
                        },
                        tint = semantic.success,
                        onClick = { onMarkComplete(activeTask) },
                    )
                    ActionMenuItem(
                        icon = Icons.Outlined.Edit,
                        label = "Edit Task",
                        tint = MaterialTheme.colorScheme.primary,
                        onClick = { onEdit(activeTask) },
                    )
                    ActionMenuItem(
                        icon = Icons.Outlined.EventRepeat,
                        label = "Reschedule Task",
                        tint = MaterialTheme.colorScheme.secondary,
                        onClick = { onReschedule(activeTask) },
                    )
                    ActionMenuItem(
                        icon = Icons.Outlined.Archive,
                        label = "Archive Task",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        onClick = { onArchive(activeTask) },
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 2.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                    )
                    ActionMenuItem(
                        icon = Icons.Outlined.Delete,
                        label = "Delete Task",
                        tint = MaterialTheme.colorScheme.error,
                        isDestructive = true,
                        onClick = { onDelete(activeTask) },
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = com.daymark.app.presentation.theme.DaymarkSizes.TouchTargetMin),
                ) {
                    Text("Close")
                }
            },
        )
    }
}

@Composable
fun TaskActionsDialog(
    task: TaskItem,
    onDismiss: () -> Unit,
    onMarkComplete: () -> Unit,
    onEdit: () -> Unit,
    onReschedule: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
) {
    TaskActionsModalHost(
        task = task,
        onDismiss = onDismiss,
        onMarkComplete = { onMarkComplete() },
        onEdit = { onEdit() },
        onReschedule = { onReschedule() },
        onArchive = { onArchive() },
        onDelete = { onDelete() },
    )
}

@Composable
private fun ActionMenuItem(
    icon: ImageVector,
    label: String,
    tint: Color,
    isDestructive: Boolean = false,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val itemShape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = com.daymark.app.presentation.theme.DaymarkSizes.TouchTargetMin)
            .daymarkPressFeedback(
                interactionSource = interactionSource,
                pressedScale = DaymarkMotionTokens.CARD_PRESS_SCALE,
            )
            .clip(itemShape)
            .then(
                if (isDestructive) {
                    Modifier.background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.32f), itemShape)
                } else {
                    Modifier
                },
            )
            .daymarkPointerHoverOverlay(
                interactionSource = interactionSource,
                shape = itemShape,
            )
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick,
            )
            .padding(vertical = 10.dp, horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (isDestructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
fun TaskDetailModalHost(
    task: TaskItem?,
    onDismiss: () -> Unit,
    onEdit: (TaskItem) -> Unit,
) {
    DaymarkAnimatedModalHost(
        targetState = task,
        onDismissRequest = onDismiss,
    ) { activeTask ->
        val dueDisplay = buildString {
            append(activeTask.dueDate.format(DetailDateFormatter))
            append(activeTask.dueTime?.let { " · ${it.format(DetailTimeFormatter)}" } ?: " · No time")
        }
        DaymarkModalScaffold(
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PriorityBadge(priority = activeTask.priority)
                    Text(
                        text = activeTask.title,
                        style = MaterialTheme.typography.headlineMedium,
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm)) {
                    Text(
                        text = activeTask.description.ifBlank { "No description provided." },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Due Date & Time",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = dueDisplay,
                                    style = DaymarkMonoTextStyle,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Local Reminder",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = activeTask.reminderLeadTime.label,
                                    style = DaymarkMonoTextStyle,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { onEdit(activeTask) }) {
                    Text("Edit Task")
                }
            },
            confirmButton = {
                Button(onClick = onDismiss) {
                    Text("Done")
                }
            },
        )
    }
}

@Composable
fun TaskDetailDialog(
    task: TaskItem,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
) {
    TaskDetailModalHost(
        task = task,
        onDismiss = onDismiss,
        onEdit = { onEdit() },
    )
}

@Composable
fun <T> RescheduleTaskModalHost(
    targetState: T?,
    taskTitle: (T) -> String,
    onDismiss: () -> Unit,
    onPresetSelected: (T, String) -> Unit,
) {
    val presets = listOf(
        "today" to "Today · 17:00",
        "tomorrow" to "Tomorrow · 09:00",
        "nextweek" to "Next Mon · 10:00",
        "notime" to "Today · No time",
    )
    DaymarkAnimatedModalHost(
        targetState = targetState,
        onDismissRequest = onDismiss,
    ) { active ->
        DaymarkModalScaffold(
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(text = "Reschedule Task", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        text = taskTitle(active),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm)) {
                    presets.chunked(2).forEach { rowPresets ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
                        ) {
                            rowPresets.forEach { (key, label) ->
                                val interactionSource = remember { MutableInteractionSource() }
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .weight(1f)
                                        .daymarkPressFeedback(
                                            interactionSource = interactionSource,
                                            pressedScale = DaymarkMotionTokens.BUTTON_PRESS_SCALE,
                                        )
                                        .clickable(
                                            interactionSource = interactionSource,
                                            indication = LocalIndication.current,
                                        ) { onPresetSelected(active, key) },
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(10.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                OutlinedButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
fun RescheduleTaskDialog(
    taskTitle: String,
    onDismiss: () -> Unit,
    onPresetSelected: (String) -> Unit,
) {
    RescheduleTaskModalHost(
        targetState = taskTitle,
        taskTitle = { it },
        onDismiss = onDismiss,
        onPresetSelected = { _, key -> onPresetSelected(key) },
    )
}

@Composable
fun <T> DeleteConfirmModalHost(
    targetState: T?,
    title: String,
    message: (T) -> String,
    confirmLabel: String = "Delete Task",
    onDismiss: () -> Unit,
    onConfirm: (T) -> Unit,
) {
    DaymarkAnimatedModalHost(
        targetState = targetState,
        onDismissRequest = onDismiss,
    ) { active ->
        DaymarkModalScaffold(
            title = {
                Text(text = title, style = MaterialTheme.typography.headlineMedium)
            },
            text = {
                Text(
                    text = message(active),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            dismissButton = {
                OutlinedButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            },
            confirmButton = {
                Button(
                    onClick = { onConfirm(active) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text(confirmLabel)
                }
            },
        )
    }
}

@Composable
fun DeleteConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String = "Delete Task",
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    DeleteConfirmModalHost(
        targetState = Unit,
        title = title,
        message = { message },
        confirmLabel = confirmLabel,
        onDismiss = onDismiss,
        onConfirm = { onConfirm() },
    )
}

@Composable
fun <T> RecurringDeleteConfirmModalHost(
    targetState: T?,
    taskTitle: (T) -> String,
    onDismiss: () -> Unit,
    onConfirmScope: (T, RecurringDeleteScope) -> Unit,
) {
    DaymarkAnimatedModalHost(
        targetState = targetState,
        onDismissRequest = onDismiss,
    ) { active ->
        var selectedScope by remember(active) { mutableStateOf(RecurringDeleteScope.THIS_OCCURRENCE) }
        DaymarkModalScaffold(
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Delete recurring task?",
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    Text(
                        text = taskTitle(active),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    RecurringDeleteScope.entries.forEach { scope ->
                        val isSelected = selectedScope == scope
                        val interactionSource = remember { MutableInteractionSource() }
                        val shape = RoundedCornerShape(12.dp)
                        Surface(
                            shape = shape,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            border = BorderStroke(
                                if (isSelected) 1.5.dp else 1.dp,
                                if (isSelected) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .daymarkPressFeedback(
                                    interactionSource = interactionSource,
                                    pressedScale = DaymarkMotionTokens.CARD_PRESS_SCALE,
                                )
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = LocalIndication.current,
                                ) { selectedScope = scope },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = { selectedScope = scope },
                                )
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(top = 6.dp, end = 4.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = scope.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = scope.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            dismissButton = {
                OutlinedButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            },
            confirmButton = {
                Button(
                    onClick = { onConfirmScope(active, selectedScope) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text("Delete")
                }
            },
        )
    }
}
