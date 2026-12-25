package com.daymark.app.presentation.screens.archive

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.daymark.app.domain.model.ArchivedTaskItem
import com.daymark.app.presentation.components.DaymarkSectionCard
import com.daymark.app.presentation.components.DaymarkSubScreenHeader
import com.daymark.app.presentation.components.DeleteConfirmModalHost
import com.daymark.app.presentation.components.PriorityBadge
import com.daymark.app.presentation.components.RecurringDeleteConfirmModalHost
import com.daymark.app.presentation.motion.DaymarkMotionTokens
import com.daymark.app.presentation.motion.LocalReducedMotion
import com.daymark.app.presentation.motion.daymarkPressFeedback
import com.daymark.app.presentation.theme.DaymarkMonoTextStyle
import com.daymark.app.presentation.theme.DaymarkSpacing

@Composable
fun TaskArchiveScreen(
    viewModel: TaskArchiveViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val archivedTasks by viewModel.archivedTasks.collectAsStateWithLifecycle()
    var pendingDelete by remember { mutableStateOf<ArchivedTaskItem?>(null) }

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
                title = "Task Archive",
                subtitle = "Separate from completed tasks",
                onBackClick = onBack,
            )

            val reducedMotion = LocalReducedMotion.current
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(DaymarkSpacing.GutterMd),
                verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
            ) {
                if (archivedTasks.isEmpty()) {
                    item {
                        DaymarkSectionCard {
                            Text(
                                text = "Archive is empty",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Archived tasks will appear here for restoration or permanent removal.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    items(archivedTasks, key = { it.id }) { item ->
                        Box(
                            modifier = Modifier.animateItem(
                                fadeInSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                                placementSpec = DaymarkMotionTokens.springItemPlacement(reducedMotion),
                                fadeOutSpec = DaymarkMotionTokens.specExit(reducedMotion),
                            ),
                        ) {
                            DaymarkSectionCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = "${item.originalDateLabel} · ${item.outcomeLabel}",
                                            style = DaymarkMonoTextStyle,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    PriorityBadge(priority = item.priority)
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm, Alignment.End),
                                ) {
                                    val restoreInteraction = remember { MutableInteractionSource() }
                                    val deleteInteraction = remember { MutableInteractionSource() }
                                    OutlinedButton(
                                        onClick = { viewModel.restoreTask(item.id) },
                                        interactionSource = restoreInteraction,
                                        shape = androidx.compose.foundation.shape.CircleShape,
                                        modifier = Modifier.daymarkPressFeedback(restoreInteraction),
                                    ) {
                                        Text("Restore", style = MaterialTheme.typography.labelSmall)
                                    }
                                    Button(
                                        onClick = { pendingDelete = item },
                                        interactionSource = deleteInteraction,
                                        shape = androidx.compose.foundation.shape.CircleShape,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.errorContainer,
                                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                        ),
                                        modifier = Modifier.daymarkPressFeedback(deleteInteraction),
                                    ) {
                                        Text("Delete Permanently", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    DeleteConfirmModalHost(
        targetState = pendingDelete?.takeIf { !it.isRecurringOccurrence },
        title = "Delete archived task?",
        message = { target ->
            "This will permanently erase \"${target.title}\" and its task history from your local database."
        },
        confirmLabel = "Delete",
        onDismiss = { pendingDelete = null },
        onConfirm = { target ->
            viewModel.deletePermanently(target.id)
            pendingDelete = null
        },
    )

    RecurringDeleteConfirmModalHost(
        targetState = pendingDelete?.takeIf { it.isRecurringOccurrence },
        taskTitle = { it.title },
        onDismiss = { pendingDelete = null },
        onConfirmScope = { target, scope ->
            viewModel.deleteRecurringPermanently(target.id, scope)
            pendingDelete = null
        },
    )
}
