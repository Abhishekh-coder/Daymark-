package com.daymark.app.presentation.screens.dashboard

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material.icons.outlined.Warning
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.daymark.app.presentation.components.DailyProgressSummaryCard
import com.daymark.app.presentation.components.DashboardCompletedTaskCard
import com.daymark.app.presentation.components.DashboardTaskCard
import com.daymark.app.presentation.components.DaymarkDashboardHeader
import com.daymark.app.presentation.components.DaymarkEmptyState
import com.daymark.app.presentation.components.DeleteConfirmModalHost
import com.daymark.app.presentation.components.RecurringDeleteConfirmModalHost
import com.daymark.app.presentation.components.RescheduleTaskModalHost
import com.daymark.app.presentation.components.TaskActionsModalHost
import com.daymark.app.presentation.components.TaskDetailModalHost
import com.daymark.app.presentation.motion.DaymarkMotionTokens
import com.daymark.app.presentation.motion.DaymarkSkeletonBlock
import com.daymark.app.presentation.motion.DaymarkStaggeredEntrance
import com.daymark.app.presentation.motion.LocalReducedMotion
import com.daymark.app.presentation.motion.daymarkElasticOverscroll
import com.daymark.app.presentation.motion.daymarkPressFeedback
import com.daymark.app.presentation.theme.DaymarkMonoTextStyle
import com.daymark.app.presentation.theme.DaymarkSpacing
import com.daymark.app.presentation.theme.LocalDaymarkColors
import com.daymark.app.presentation.theme.rememberDaymarkLayoutSpec

@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onNavigateToUpcoming: () -> Unit,
    onNavigateToProfile: () -> Unit,
    onNavigateToEditTask: (String) -> Unit,
    modifier: Modifier = Modifier,
    playInitialEntrance: Boolean = false,
    onInitialEntrancePlayed: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val semantic = LocalDaymarkColors.current
    val reducedMotion = LocalReducedMotion.current
    val snackbarHostState = remember { SnackbarHostState() }

    var detailTaskId by remember { mutableStateOf<String?>(null) }
    var actionsTaskId by remember { mutableStateOf<String?>(null) }
    var rescheduleTaskId by remember { mutableStateOf<String?>(null) }
    var deleteTaskId by remember { mutableStateOf<String?>(null) }
    var recentlyCompletedIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    var entranceVisible by rememberSaveable { mutableStateOf(!playInitialEntrance || reducedMotion) }
    LaunchedEffect(playInitialEntrance, reducedMotion) {
        if (playInitialEntrance) {
            entranceVisible = true
            onInitialEntrancePlayed()
        }
    }

    val onToggleComplete = remember(viewModel) {
        { taskId: String ->
            recentlyCompletedIds = recentlyCompletedIds + taskId
            viewModel.completeTask(taskId)
        }
    }
    val onUndoCompletion = remember(viewModel) {
        { taskId: String ->
            recentlyCompletedIds = recentlyCompletedIds - taskId
            viewModel.undoCompletion(taskId)
        }
    }
    val onCardClick = remember { { taskId: String -> detailTaskId = taskId } }
    val onMenuClick = remember { { taskId: String -> actionsTaskId = taskId } }
    val onArchiveTask = remember(viewModel) { { taskId: String -> viewModel.archiveTask(taskId) } }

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
                viewModel.dismissUndoBanner()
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
            DaymarkDashboardHeader(
                dateLabel = state.dateLabel,
                profileInitials = state.profileInitials,
                profileName = state.profileName.ifBlank { "Local Profile" },
                profilePhotoUri = state.profilePhotoUri,
                decodeAvatarBitmap = viewModel::decodeAvatarBitmap,
                onProfileClick = onNavigateToProfile,
            )

            val layoutSpec = rememberDaymarkLayoutSpec()
            val isInitialLoading = state.dateLabel.isBlank()
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter,
            ) {
                AnimatedContent(
                    targetState = isInitialLoading,
                    transitionSpec = {
                        if (reducedMotion) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else {
                            fadeIn(DaymarkMotionTokens.specStandard(false)) togetherWith
                                fadeOut(DaymarkMotionTokens.specSmall(false))
                        }
                    },
                    label = "dashboardLoadingTransition",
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
                            DaymarkSkeletonBlock(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(156.dp),
                                shape = RoundedCornerShape(24.dp),
                            )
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
                // Today / Upcoming Filter Row (No Add Task button on dashboard)
                item(key = "filter-row", contentType = "filter_row") {
                    DaymarkStaggeredEntrance(visible = entranceVisible, delayMillis = 0) {
                        val upcomingInteraction = remember { MutableInteractionSource() }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterXs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                            ) {
                                Text(
                                    text = "Today",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                )
                            }
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .daymarkPressFeedback(
                                        interactionSource = upcomingInteraction,
                                        pressedScale = DaymarkMotionTokens.BUTTON_PRESS_SCALE,
                                    )
                                    .clickable(
                                        interactionSource = upcomingInteraction,
                                        indication = LocalIndication.current,
                                        onClick = onNavigateToUpcoming,
                                    ),
                            ) {
                                Text(
                                    text = "Upcoming",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }

                // Daily Progress Summary
                item(key = "summary-card", contentType = "summary_card") {
                    DaymarkStaggeredEntrance(visible = entranceVisible, delayMillis = 45) {
                        DailyProgressSummaryCard(
                            scheduledTodayCount = state.scheduledTodayCount,
                            completedTodayCount = state.completedTodayCount,
                            pendingTodayCount = state.pendingTodayCount,
                            overdueCount = state.overdueCount,
                            completionPercent = state.completionPercent,
                        )
                    }
                }

                val isAllEmpty = state.overdueTaskCards.isEmpty() &&
                    state.todayTaskCards.isEmpty() &&
                    state.completedTaskCards.isEmpty()

                if (isAllEmpty) {
                    // Empty state strictly WITHOUT an Add Task CTA button
                    item(key = "empty-dashboard", contentType = "empty_dashboard") {
                        DaymarkStaggeredEntrance(visible = entranceVisible, delayMillis = 85) {
                            EmptyStateMotionReveal(
                                modifier = Modifier.animateItem(
                                    fadeInSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                                    placementSpec = DaymarkMotionTokens.springItemPlacement(reducedMotion),
                                    fadeOutSpec = DaymarkMotionTokens.specExit(reducedMotion),
                                ),
                            ) {
                                DashboardEmptyStateCard()
                            }
                        }
                    }
                } else {
                    // 1. Overdue Tasks Section (Always before Today's Tasks)
                    item(key = "header-overdue", contentType = "section_header") {
                        DaymarkStaggeredEntrance(visible = entranceVisible, delayMillis = 80) {
                            SectionHeaderRow(
                                icon = Icons.Outlined.Warning,
                                title = "Overdue Tasks",
                                count = state.overdueTaskCards.size,
                                titleColor = MaterialTheme.colorScheme.error,
                                badgeContainer = MaterialTheme.colorScheme.errorContainer,
                                badgeContent = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                    if (state.overdueTaskCards.isEmpty()) {
                        item(key = "empty-overdue", contentType = "empty_section") {
                            EmptyStateMotionReveal(
                                modifier = Modifier.animateItem(
                                    fadeInSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                                    placementSpec = DaymarkMotionTokens.springItemPlacement(reducedMotion),
                                    fadeOutSpec = DaymarkMotionTokens.specExit(reducedMotion),
                                ),
                            ) {
                                EmptySectionPlaceholder("No overdue tasks")
                            }
                        }
                    } else {
                        items(
                            items = state.overdueTaskCards,
                            key = { "overdue-${it.id}" },
                            contentType = { "task_card" },
                        ) { card ->
                            DashboardTaskCard(
                                card = card,
                                isOverdue = true,
                                onToggleComplete = onToggleComplete,
                                onCardClick = onCardClick,
                                onMenuClick = onMenuClick,
                                onSwipeComplete = onToggleComplete,
                                onSwipeArchive = onArchiveTask,
                                modifier = Modifier.animateItem(
                                    fadeInSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                                    placementSpec = DaymarkMotionTokens.springItemPlacement(reducedMotion),
                                    fadeOutSpec = DaymarkMotionTokens.specExit(reducedMotion),
                                ),
                            )
                        }
                    }

                    // 2. Today's Tasks Section
                    item(key = "header-today", contentType = "section_header") {
                        DaymarkStaggeredEntrance(visible = entranceVisible, delayMillis = 100) {
                            SectionHeaderRow(
                                icon = Icons.Outlined.Today,
                                title = "Today's Tasks",
                                count = state.todayTaskCards.size,
                                titleColor = MaterialTheme.colorScheme.onSurface,
                                badgeContainer = MaterialTheme.colorScheme.surfaceContainerHigh,
                                badgeContent = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (state.todayTaskCards.isEmpty()) {
                        item(key = "empty-today", contentType = "empty_section") {
                            EmptyStateMotionReveal(
                                modifier = Modifier.animateItem(
                                    fadeInSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                                    placementSpec = DaymarkMotionTokens.springItemPlacement(reducedMotion),
                                    fadeOutSpec = DaymarkMotionTokens.specExit(reducedMotion),
                                ),
                            ) {
                                EmptySectionPlaceholder("All today's tasks are done")
                            }
                        }
                    } else {
                        items(
                            items = state.todayTaskCards,
                            key = { "today-${it.id}" },
                            contentType = { "task_card" },
                        ) { card ->
                            DashboardTaskCard(
                                card = card,
                                isOverdue = false,
                                onToggleComplete = onToggleComplete,
                                onCardClick = onCardClick,
                                onMenuClick = onMenuClick,
                                onSwipeComplete = onToggleComplete,
                                onSwipeArchive = onArchiveTask,
                                modifier = Modifier.animateItem(
                                    fadeInSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                                    placementSpec = DaymarkMotionTokens.springItemPlacement(reducedMotion),
                                    fadeOutSpec = DaymarkMotionTokens.specExit(reducedMotion),
                                ),
                            )
                        }
                    }

                    // 3. Completed Tasks Section
                    item(key = "header-completed", contentType = "section_header") {
                        DaymarkStaggeredEntrance(visible = entranceVisible, delayMillis = 120) {
                            SectionHeaderRow(
                                icon = Icons.Outlined.CheckCircle,
                                title = "Completed Tasks",
                                count = state.completedTaskCards.size,
                                titleColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                badgeContainer = semantic.successContainer,
                                badgeContent = semantic.onSuccessContainer,
                            )
                        }
                    }
                    if (state.completedTaskCards.isEmpty()) {
                        item(key = "empty-completed", contentType = "empty_section") {
                            EmptyStateMotionReveal(
                                modifier = Modifier.animateItem(
                                    fadeInSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                                    placementSpec = DaymarkMotionTokens.springItemPlacement(reducedMotion),
                                    fadeOutSpec = DaymarkMotionTokens.specExit(reducedMotion),
                                ),
                            ) {
                                EmptySectionPlaceholder("No completed tasks yet")
                            }
                        }
                    } else {
                        items(
                            items = state.completedTaskCards,
                            key = { "completed-${it.id}" },
                            contentType = { "completed_card" },
                        ) { card ->
                            DashboardCompletedTaskCard(
                                card = card,
                                onUndo = onUndoCompletion,
                                animateReveal = card.id in recentlyCompletedIds,
                                modifier = Modifier.animateItem(
                                    fadeInSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                                    placementSpec = DaymarkMotionTokens.springItemPlacement(reducedMotion),
                                    fadeOutSpec = DaymarkMotionTokens.specExit(reducedMotion),
                                ),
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

    TaskDetailModalHost(
        task = detailTaskId?.let { state.findTaskById(it) },
        onDismiss = { detailTaskId = null },
        onEdit = { task ->
            detailTaskId = null
            onNavigateToEditTask(task.id)
        },
    )

    TaskActionsModalHost(
        task = actionsTaskId?.let { state.findTaskById(it) },
        onDismiss = { actionsTaskId = null },
        onMarkComplete = { task ->
            actionsTaskId = null
            onToggleComplete(task.id)
        },
        onEdit = { task ->
            actionsTaskId = null
            onNavigateToEditTask(task.id)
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

@Composable
private fun DashboardEmptyStateCard() {
    DaymarkEmptyState(
        icon = Icons.Outlined.EventAvailable,
        title = "No tasks for today",
        subtitle = "Your local schedule is clear. Use the Add Task tab below whenever you are ready to schedule a new task.",
    )
}

@Composable
private fun SectionHeaderRow(
    icon: ImageVector,
    title: String,
    count: Int,
    titleColor: Color,
    badgeContainer: Color,
    badgeContent: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = titleColor,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = titleColor,
            )
        }
        Surface(
            shape = CircleShape,
            color = badgeContainer,
        ) {
            val reducedMotion = LocalReducedMotion.current
            AnimatedContent(
                targetState = count,
                transitionSpec = {
                    if (reducedMotion) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        fadeIn(DaymarkMotionTokens.specSmall(false)) togetherWith
                            fadeOut(DaymarkMotionTokens.specMicro(false))
                    }
                },
                label = "sectionCount_$title",
            ) { displayCount ->
                Text(
                    text = displayCount.toString(),
                    style = DaymarkMonoTextStyle,
                    color = badgeContent,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun EmptySectionPlaceholder(message: String) {
    Text(
        text = message,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 6.dp),
    )
}

@Composable
private fun EmptyStateMotionReveal(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val reducedMotion = LocalReducedMotion.current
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
        modifier = modifier.graphicsLayer {
            alpha = p.coerceIn(0f, 1f)
            val s = 0.95f + 0.05f * p
            scaleX = s
            scaleY = s
            translationY = initialOffsetPx * (1f - p)
        },
    ) {
        content()
    }
}
