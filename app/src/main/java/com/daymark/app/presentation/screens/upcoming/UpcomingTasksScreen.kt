package com.daymark.app.presentation.screens.upcoming

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.daymark.app.domain.engine.DeadlineCountdown
import com.daymark.app.presentation.components.DaymarkEmptyState
import com.daymark.app.presentation.components.DaymarkSectionCard
import com.daymark.app.presentation.components.DaymarkSubScreenHeader
import com.daymark.app.presentation.components.DeadlineCountdownBadge
import com.daymark.app.presentation.components.DeleteConfirmModalHost
import com.daymark.app.presentation.components.RecurringDeleteConfirmModalHost
import com.daymark.app.presentation.components.RescheduleTaskModalHost
import com.daymark.app.presentation.components.TaskActionsModalHost
import com.daymark.app.presentation.components.TaskCard
import com.daymark.app.presentation.motion.DaymarkExpandableSection
import com.daymark.app.presentation.motion.DaymarkMotionTokens
import com.daymark.app.presentation.motion.DaymarkSkeletonBlock
import com.daymark.app.presentation.motion.LocalReducedMotion
import com.daymark.app.presentation.motion.daymarkElasticOverscroll
import com.daymark.app.presentation.motion.daymarkPressFeedback
import com.daymark.app.presentation.theme.DaymarkMonoTextStyle
import com.daymark.app.presentation.theme.DaymarkSpacing
import com.daymark.app.presentation.theme.rememberDaymarkLayoutSpec
import java.time.format.DateTimeFormatter

private val UpcomingChildDateFmt = DateTimeFormatter.ofPattern("EEE, MMM d")
private val UpcomingChildTimeFmt = DateTimeFormatter.ofPattern("HH:mm")

@Composable
fun UpcomingTasksScreen(
    viewModel: UpcomingViewModel,
    onBackToToday: () -> Unit,
    onEditTask: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var actionsTaskId by remember { mutableStateOf<String?>(null) }
    var rescheduleTaskId by remember { mutableStateOf<String?>(null) }
    var deleteTaskId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(state.lastCompletedTaskId, state.lastCompletedTaskTitle) {
        val completedId = state.lastCompletedTaskId
        val completedTitle = state.lastCompletedTaskTitle
        if (completedId != null && completedTitle != null) {
            val result = snackbarHostState.showSnackbar(
                message = "Completed: $completedTitle",
                actionLabel = "Undo",
                duration = SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) {
                viewModel.undoCompletion(completedId)
            } else {
                viewModel.dismissSnackbar()
            }
        }
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            DaymarkSubScreenHeader(
                title = "Upcoming Tasks",
                subtitle = "Future-dated schedule",
                onBackClick = onBackToToday,
            )

            val reducedMotion = LocalReducedMotion.current
            val layoutSpec = rememberDaymarkLayoutSpec()
            var isInitialLoading by remember(reducedMotion) {
                mutableStateOf(!reducedMotion && state.groups.isEmpty())
            }
            LaunchedEffect(state.groups.isNotEmpty(), reducedMotion) {
                if (state.groups.isNotEmpty() || reducedMotion) {
                    isInitialLoading = false
                } else {
                    kotlinx.coroutines.delay(180)
                    isInitialLoading = false
                }
            }
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter,
            ) {
                AnimatedContent(
                    targetState = isInitialLoading && state.groups.isEmpty(),
                    transitionSpec = {
                        if (reducedMotion) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else {
                            fadeIn(DaymarkMotionTokens.specStandard(false)) togetherWith
                                fadeOut(DaymarkMotionTokens.specSmall(false))
                        }
                    },
                    label = "upcomingLoadingTransition",
                ) { loading ->
                    if (loading) {
                        Column(
                            modifier = Modifier
                                .fillMaxHeight()
                                .widthIn(max = layoutSpec.maxContentWidth)
                                .fillMaxWidth()
                                .padding(
                                    horizontal = layoutSpec.horizontalGutter,
                                    vertical = DaymarkSpacing.GutterMd,
                                ),
                            verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterLg),
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterXs)) {
                                DaymarkSkeletonBlock(
                                    modifier = Modifier.size(width = 76.dp, height = 32.dp),
                                    shape = CircleShape,
                                )
                                DaymarkSkeletonBlock(
                                    modifier = Modifier.size(width = 96.dp, height = 32.dp),
                                    shape = CircleShape,
                                )
                            }
                            repeat(3) {
                                DaymarkSkeletonBlock(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(74.dp),
                                    shape = RoundedCornerShape(16.dp),
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxHeight()
                                .widthIn(max = layoutSpec.maxContentWidth)
                                .fillMaxWidth()
                                .daymarkElasticOverscroll(),
                            contentPadding = PaddingValues(
                                horizontal = layoutSpec.horizontalGutter,
                                vertical = DaymarkSpacing.GutterMd,
                            ),
                            verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterLg),
                        ) {
                item(key = "upcoming-filter-row") {
                    val todayChipInteraction = remember { MutableInteractionSource() }
                    Row(horizontalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterXs)) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            modifier = Modifier
                                .daymarkPressFeedback(
                                    interactionSource = todayChipInteraction,
                                    pressedScale = DaymarkMotionTokens.BUTTON_PRESS_SCALE,
                                )
                                .clickable(
                                    interactionSource = todayChipInteraction,
                                    indication = LocalIndication.current,
                                    onClick = onBackToToday,
                                ),
                        ) {
                            Text(
                                text = "Today",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                        ) {
                            Text(
                                text = "Upcoming",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            )
                        }
                    }
                }

                if (state.groups.isEmpty()) {
                    item(key = "upcoming-empty") {
                        val density = LocalDensity.current
                        val initialOffsetPx = with(density) { 12.dp.toPx() }
                        val progress = remember(reducedMotion) { Animatable(if (reducedMotion) 1f else 0f) }
                        LaunchedEffect(reducedMotion) {
                            if (reducedMotion) {
                                progress.snapTo(1f)
                            } else {
                                progress.animateTo(1f, DaymarkMotionTokens.springSubtleFloat(false))
                            }
                        }
                        val p = progress.value
                        Box(
                            modifier = Modifier
                                .animateItem(
                                    fadeInSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                                    placementSpec = DaymarkMotionTokens.springItemPlacement(reducedMotion),
                                    fadeOutSpec = DaymarkMotionTokens.specExit(reducedMotion),
                                )
                                .graphicsLayer {
                                    alpha = p.coerceIn(0f, 1f)
                                    val s = 0.95f + 0.05f * p
                                    scaleX = s
                                    scaleY = s
                                    translationY = initialOffsetPx * (1f - p)
                                },
                        ) {
                            DaymarkEmptyState(
                                icon = Icons.Outlined.CalendarToday,
                                title = "No upcoming tasks scheduled",
                                subtitle = "Future-dated tasks will appear here grouped by due date.",
                            )
                        }
                    }
                } else {
                    state.groups.forEach { group ->
                        item(key = "header-${group.date}") {
                            Text(
                                text = group.headerLabel,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.animateItem(
                                    fadeInSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                                    placementSpec = DaymarkMotionTokens.springItemPlacement(reducedMotion),
                                    fadeOutSpec = DaymarkMotionTokens.specExit(reducedMotion),
                                ),
                            )
                        }
                        items(group.entries, key = { it.stableKey }) { entry ->
                            when (entry) {
                                is UpcomingEntry.SingleTask -> {
                                    val task = entry.task
                                    val countdown = state.countdownsByTaskId[task.id]
                                    TaskCard(
                                        task = task,
                                        isOverdue = countdown is DeadlineCountdown.Overdue,
                                        isLate = countdown is DeadlineCountdown.Late,
                                        countdownLabel = countdown?.label,
                                        isCountdownOverdue = countdown is DeadlineCountdown.Overdue,
                                        isCountdownLate = countdown is DeadlineCountdown.Late,
                                        onToggleComplete = { viewModel.completeTask(task.id) },
                                        onCardClick = { onEditTask(task.id) },
                                        onMenuClick = { actionsTaskId = task.id },
                                        modifier = Modifier.animateItem(
                                            fadeInSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                                            placementSpec = DaymarkMotionTokens.springItemPlacement(reducedMotion),
                                            fadeOutSpec = DaymarkMotionTokens.specExit(reducedMotion),
                                        ),
                                    )
                                }
                                is UpcomingEntry.RecurringSeriesGroup -> {
                                    val nextCountdown = state.countdownsByTaskId[entry.nextOccurrence.id]
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .animateItem(
                                                fadeInSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                                                placementSpec = DaymarkMotionTokens.springItemPlacement(reducedMotion),
                                                fadeOutSpec = DaymarkMotionTokens.specExit(reducedMotion),
                                            ),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        TaskCard(
                                            task = entry.nextOccurrence,
                                            isOverdue = nextCountdown is DeadlineCountdown.Overdue,
                                            isLate = nextCountdown is DeadlineCountdown.Late,
                                            countdownLabel = nextCountdown?.label,
                                            isCountdownOverdue = nextCountdown is DeadlineCountdown.Overdue,
                                            isCountdownLate = nextCountdown is DeadlineCountdown.Late,
                                            onToggleComplete = { viewModel.completeTask(entry.nextOccurrence.id) },
                                            onCardClick = { onEditTask(entry.nextOccurrence.id) },
                                            onMenuClick = { actionsTaskId = entry.nextOccurrence.id },
                                        )

                                        if (entry.additionalCount > 0) {
                                            val toggleInteraction = remember { MutableInteractionSource() }
                                            val toggleLabel = if (entry.isExpanded) {
                                                "Hide upcoming"
                                            } else {
                                                "Show ${entry.additionalCount} more"
                                            }
                                            Surface(
                                                shape = RoundedCornerShape(12.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 12.dp)
                                                    .daymarkPressFeedback(
                                                        interactionSource = toggleInteraction,
                                                        pressedScale = DaymarkMotionTokens.CARD_PRESS_SCALE,
                                                    )
                                                    .clickable(
                                                        interactionSource = toggleInteraction,
                                                        indication = LocalIndication.current,
                                                    ) { viewModel.toggleSeriesExpanded(entry.seriesId) }
                                                    .semantics {
                                                        contentDescription = "$toggleLabel occurrences for ${entry.nextOccurrence.title}"
                                                    },
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                        modifier = Modifier.weight(1f),
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Outlined.Repeat,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.primary,
                                                            modifier = Modifier.size(14.dp),
                                                        )
                                                        Text(
                                                            text = "${entry.frequencyLabel} · $toggleLabel",
                                                            style = MaterialTheme.typography.labelMedium,
                                                            color = MaterialTheme.colorScheme.primary,
                                                        )
                                                    }
                                                    Icon(
                                                        imageVector = if (entry.isExpanded) {
                                                            Icons.Outlined.ExpandLess
                                                        } else {
                                                            Icons.Outlined.ExpandMore
                                                        },
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                }
                                            }

                                            DaymarkExpandableSection(expanded = entry.isExpanded) {
                                                Surface(
                                                    shape = RoundedCornerShape(12.dp),
                                                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(start = 12.dp),
                                                ) {
                                                    Column(modifier = Modifier.fillMaxWidth()) {
                                                        entry.additionalOccurrences.forEachIndexed { idx, occ ->
                                                            val timeText = occ.dueTime?.format(UpcomingChildTimeFmt) ?: "All-day"
                                                            Row(
                                                                modifier = Modifier
                                                                    .fillMaxWidth()
                                                                    .clickable { onEditTask(occ.id) }
                                                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                                verticalAlignment = Alignment.CenterVertically,
                                                            ) {
                                                                Column(
                                                                    modifier = Modifier.weight(1f),
                                                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                                                ) {
                                                                    Text(
                                                                        text = occ.dueDate.format(UpcomingChildDateFmt),
                                                                        style = MaterialTheme.typography.bodyMedium,
                                                                        color = MaterialTheme.colorScheme.onSurface,
                                                                    )
                                                                    Text(
                                                                        text = timeText,
                                                                        style = DaymarkMonoTextStyle,
                                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                    )
                                                                    val childCountdown = state.countdownsByTaskId[occ.id]
                                                                    if (childCountdown?.label != null) {
                                                                        DeadlineCountdownBadge(
                                                                            label = childCountdown.label!!,
                                                                            isOverdue = childCountdown is DeadlineCountdown.Overdue,
                                                                        )
                                                                    }
                                                                }
                                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                                    Text(
                                                                        text = "Done",
                                                                        style = MaterialTheme.typography.labelSmall,
                                                                        color = MaterialTheme.colorScheme.primary,
                                                                        modifier = Modifier
                                                                            .clickable { viewModel.completeTask(occ.id) }
                                                                            .padding(horizontal = 6.dp, vertical = 4.dp),
                                                                    )
                                                                    Text(
                                                                        text = "Actions",
                                                                        style = MaterialTheme.typography.labelSmall,
                                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                        modifier = Modifier
                                                                            .clickable { actionsTaskId = occ.id }
                                                                            .padding(horizontal = 6.dp, vertical = 4.dp),
                                                                    )
                                                                }
                                                            }
                                                            if (idx < entry.additionalOccurrences.lastIndex) {
                                                                HorizontalDivider(
                                                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                                                )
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
                    }
                }
            }
                    }
                }
            }
        }
    }

    TaskActionsModalHost(
        task = actionsTaskId?.let { state.findTaskById(it) },
        onDismiss = { actionsTaskId = null },
        onMarkComplete = { task ->
            actionsTaskId = null
            viewModel.completeTask(task.id)
        },
        onEdit = { task ->
            actionsTaskId = null
            onEditTask(task.id)
        },
        onReschedule = { task ->
            actionsTaskId = null
            rescheduleTaskId = task.id
        },
        onArchive = { task ->
            actionsTaskId = null
            viewModel.archiveTask(task.id)
        },
        onDelete = { task ->
            actionsTaskId = null
            deleteTaskId = task.id
        },
    )

    RescheduleTaskModalHost(
        targetState = rescheduleTaskId?.let { state.findTaskById(it) },
        taskTitle = { it.title },
        onDismiss = { rescheduleTaskId = null },
        onPresetSelected = { task, preset ->
            rescheduleTaskId = null
            viewModel.rescheduleTask(task.id, preset)
        },
    )

    val pendingDeleteTask = deleteTaskId?.let { state.findTaskById(it) }
    DeleteConfirmModalHost(
        targetState = pendingDeleteTask?.takeIf { !it.isRecurringOccurrence },
        title = "Delete task permanently?",
        message = { "This task will be removed from your local database and cannot be recovered." },
        onDismiss = { deleteTaskId = null },
        onConfirm = { task ->
            deleteTaskId = null
            viewModel.deleteTask(task.id)
        },
    )

    RecurringDeleteConfirmModalHost(
        targetState = pendingDeleteTask?.takeIf { it.isRecurringOccurrence },
        taskTitle = { it.title },
        onDismiss = { deleteTaskId = null },
        onConfirmScope = { task, scope ->
            deleteTaskId = null
            viewModel.deleteRecurringTask(task.id, scope)
        },
    )
}
