package com.daymark.app.presentation.screens.addtask

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddTask
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.presentation.components.DaymarkDatePickerDialog
import com.daymark.app.presentation.components.DaymarkSectionCard
import com.daymark.app.presentation.components.DaymarkSelectableChip
import com.daymark.app.presentation.components.DaymarkSubScreenHeader
import com.daymark.app.presentation.components.DaymarkTextField
import com.daymark.app.presentation.components.DaymarkTimePickerDialog
import com.daymark.app.presentation.components.EisenhowerPrioritySelector
import com.daymark.app.presentation.components.LocalReminderConfigurationContent
import com.daymark.app.presentation.components.PriorityBadge
import com.daymark.app.presentation.components.RecurrenceConfigurationContent
import com.daymark.app.presentation.motion.DaymarkMotionTokens
import com.daymark.app.presentation.motion.LocalReducedMotion
import com.daymark.app.presentation.motion.daymarkPointerHoverOverlay
import com.daymark.app.presentation.motion.daymarkPressFeedback
import com.daymark.app.presentation.motion.daymarkValidationShake
import com.daymark.app.presentation.theme.DaymarkMonoTextStyle
import com.daymark.app.presentation.theme.DaymarkSpacing
import com.daymark.app.presentation.theme.rememberDaymarkLayoutSpec
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private val DateFormat = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy")
private val TimeFormat = DateTimeFormatter.ofPattern("HH:mm")

private enum class ActiveTimePickerTarget {
    DUE_TIME,
    START_TIME,
    END_TIME,
}

@Composable
fun AddTaskScreen(
    viewModel: AddTaskViewModel,
    onCancel: () -> Unit,
    onTaskSaved: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val mode by viewModel.mode.collectAsStateWithLifecycle()
    val bulkState by viewModel.bulkState.collectAsStateWithLifecycle()
    val pagerState = rememberPagerState(
        initialPage = state.currentStage.index,
        pageCount = { AddTaskStage.entries.size },
    )
    val scope = rememberCoroutineScope()
    var lastHandledSaveToken by remember { mutableStateOf(state.savedEventToken) }
    var lastHandledBulkSaveToken by remember { mutableStateOf(bulkState.savedEventToken) }
    val snackbarHostState = remember { androidx.compose.material3.SnackbarHostState() }

    val reducedMotion = LocalReducedMotion.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val currentStageState by rememberUpdatedState(state.currentStage)
    var titleShakeSignal by remember { mutableIntStateOf(0) }

    val dismissKeyboard: () -> Unit = remember(focusManager, keyboardController) {
        {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
    }

    BackHandler(enabled = mode == AddTaskMode.SINGLE && state.currentStage != AddTaskStage.DETAILS) {
        dismissKeyboard()
        viewModel.goToPreviousStage()
    }
    BackHandler(enabled = mode == AddTaskMode.BULK && bulkState.currentStage != BulkAddStage.ENTER_TASKS) {
        dismissKeyboard()
        viewModel.goToPreviousBulkStage()
    }

    LaunchedEffect(state.savedEventToken) {
        if (state.savedEventToken > lastHandledSaveToken) {
            lastHandledSaveToken = state.savedEventToken
            dismissKeyboard()
            onTaskSaved()
        }
    }

    LaunchedEffect(bulkState.savedEventToken) {
        if (bulkState.savedEventToken > lastHandledBulkSaveToken) {
            lastHandledBulkSaveToken = bulkState.savedEventToken
            dismissKeyboard()
            val message = bulkState.savedMessage
            if (!message.isNullOrBlank()) {
                snackbarHostState.showSnackbar(message)
            }
            onTaskSaved()
        }
    }

    LaunchedEffect(state.currentStage, reducedMotion) {
        // Always dismiss the soft keyboard when transitioning between stages (including
        // entering Date, Time & Recurrence and returning to Details) so it only opens on
        // explicit text field interaction.
        dismissKeyboard()
        if (pagerState.currentPage != state.currentStage.index) {
            if (reducedMotion) {
                pagerState.scrollToPage(state.currentStage.index)
            } else {
                pagerState.animateScrollToPage(
                    page = state.currentStage.index,
                    animationSpec = DaymarkMotionTokens.specScreenEnter(false),
                )
            }
        }
    }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { scrolling ->
                if (scrolling) {
                    dismissKeyboard()
                }
            }
    }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { page ->
                dismissKeyboard()
                val stage = AddTaskStage.entries[page]
                if (currentStageState != stage) {
                    viewModel.setStage(stage)
                }
            }
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { androidx.compose.material3.SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            val subtitleText = if (mode == AddTaskMode.SINGLE) {
                "Stored locally on device · Step ${state.currentStage.index + 1} of 4"
            } else {
                "Atomic batch create · Step ${bulkState.currentStage.index + 1} of 3"
            }
            DaymarkSubScreenHeader(
                title = "Add Task",
                subtitle = subtitleText,
                leadingIcon = {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AddTask,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                },
                trailingContent = {
                    TextButton(onClick = {
                        dismissKeyboard()
                        viewModel.resetForm()
                        viewModel.resetBulkForm()
                        onCancel()
                    }) {
                        Text(
                            text = "Cancel",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )

            val layoutSpec = rememberDaymarkLayoutSpec()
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
                        .fillMaxWidth(),
                ) {
                    AddTaskModeToggle(
                        selectedMode = mode,
                        onSelectMode = {
                            dismissKeyboard()
                            viewModel.selectMode(it)
                        },
                        modifier = Modifier.padding(
                            horizontal = layoutSpec.horizontalGutter,
                            vertical = 8.dp,
                        ),
                    )

                    if (mode == AddTaskMode.BULK) {
                        BulkAddStageIndicator(
                            currentStage = bulkState.currentStage,
                            onStageClick = { target ->
                                dismissKeyboard()
                                viewModel.goToBulkStage(target)
                            },
                            modifier = Modifier.padding(
                                horizontal = layoutSpec.horizontalGutter,
                                vertical = 4.dp,
                            ),
                        )
                        BulkAddBody(
                            bulkState = bulkState,
                            today = state.dueDate,
                            onRawInputChange = viewModel::updateBulkRawInput,
                            onSelectSharedPriority = viewModel::selectBulkSharedPriority,
                            onSelectSharedDueDate = viewModel::selectBulkSharedDueDate,
                            onSelectSharedDueTime = viewModel::selectBulkSharedDueTime,
                            onSharedRepeatToggle = viewModel::setBulkSharedRepeatEnabled,
                            onSelectSharedFrequency = viewModel::selectBulkSharedRecurrenceFrequency,
                            onToggleSharedWeekday = viewModel::toggleBulkSharedWeekday,
                            onSelectSharedDayOfMonth = viewModel::selectBulkSharedDayOfMonth,
                            onSharedLastDayToggle = viewModel::setBulkSharedLastDayOfMonth,
                            onSharedReminderToggle = viewModel::setBulkSharedReminderEnabled,
                            onSelectSharedLeadTime = viewModel::selectBulkSharedReminderLeadTime,
                            onEditItemTitle = viewModel::updateBulkItemTitle,
                            onEditItemDescription = viewModel::updateBulkItemDescription,
                            onRemoveItem = viewModel::removeBulkItem,
                            onToggleItemExpanded = viewModel::toggleBulkItemExpanded,
                            onSetItemPriorityOverride = viewModel::setBulkItemPriorityOverride,
                            onSetItemDueDateOverride = viewModel::setBulkItemDueDateOverride,
                            onSetItemDueTimeOverride = viewModel::setBulkItemDueTimeOverride,
                            onSetItemRecurrenceOverride = viewModel::setBulkItemRecurrenceOverride,
                            onToggleItemWeekdayOverride = viewModel::toggleBulkItemWeekdayOverride,
                            onSetItemDayOfMonthOverride = viewModel::setBulkItemDayOfMonthOverride,
                            onSetItemLastDayOverride = viewModel::setBulkItemLastDayOverride,
                            onClearItemOverrides = viewModel::clearBulkItemOverrides,
                            onSetItemReminderOverride = viewModel::setBulkItemReminderOverride,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        BulkAddBottomBar(
                            bulkState = bulkState,
                            onBack = {
                                dismissKeyboard()
                                viewModel.goToPreviousBulkStage()
                            },
                            onCancel = {
                                dismissKeyboard()
                                viewModel.resetBulkForm()
                                onCancel()
                            },
                            onNext = {
                                dismissKeyboard()
                                viewModel.goToNextBulkStage()
                            },
                            onCreateBatch = {
                                dismissKeyboard()
                                viewModel.saveBulkTasks()
                            },
                        )
                        return@Column
                    }

                    StackedStageIndicator(
                        currentStage = state.currentStage,
                        onStageClick = { target ->
                            dismissKeyboard()
                            viewModel.setStage(target)
                            scope.launch {
                                if (reducedMotion) {
                                    pagerState.scrollToPage(target.index)
                                } else {
                                    pagerState.animateScrollToPage(
                                        page = target.index,
                                        animationSpec = DaymarkMotionTokens.specScreenEnter(false),
                                    )
                                }
                            }
                        },
                        modifier = Modifier.padding(
                            horizontal = layoutSpec.horizontalGutter,
                            vertical = DaymarkSpacing.GutterSm,
                        ),
                    )

                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    ) { page ->
                        when (AddTaskStage.entries[page]) {
                            AddTaskStage.DETAILS -> StageDetailsPage(
                                state = state,
                                externalShakeSignal = titleShakeSignal,
                                onTitleChange = viewModel::updateTitle,
                                onDescriptionChange = viewModel::updateDescription,
                            )
                            AddTaskStage.PRIORITY -> StagePriorityPage(
                                state = state,
                                onSelectPriority = viewModel::selectPriority,
                            )
                            AddTaskStage.SCHEDULE -> StageScheduleRecurrencePage(
                                state = state,
                                onSelectDate = viewModel::updateDueDate,
                                onSelectStartTime = viewModel::updateStartTime,
                                onSelectEndTime = viewModel::updateEndTime,
                                onSelectDueTime = viewModel::updateDueTime,
                                onRepeatToggle = viewModel::setRepeatEnabled,
                                onSelectFrequency = viewModel::selectRecurrenceFrequency,
                                onToggleWeekday = viewModel::toggleWeekday,
                                onSelectDayOfMonth = viewModel::selectDayOfMonth,
                                onLastDayOfMonthToggle = viewModel::setLastDayOfMonth,
                            )
                            AddTaskStage.REMINDER -> StageReminderSavePage(
                                state = state,
                                onReminderToggle = viewModel::setReminderEnabled,
                                onSelectLeadTime = viewModel::selectReminderLeadTime,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = layoutSpec.horizontalGutter, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
                    ) {
                        val secondaryInteraction = remember { MutableInteractionSource() }
                        val primaryInteraction = remember { MutableInteractionSource() }
                        if (state.currentStage.index > 0) {
                            OutlinedButton(
                                onClick = {
                                    dismissKeyboard()
                                    viewModel.goToPreviousStage()
                                },
                                interactionSource = secondaryInteraction,
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .daymarkPressFeedback(secondaryInteraction),
                            ) {
                                Text("Back", style = MaterialTheme.typography.labelLarge)
                            }
                        } else {
                            OutlinedButton(
                                onClick = {
                                    dismissKeyboard()
                                    viewModel.resetForm()
                                    onCancel()
                                },
                                interactionSource = secondaryInteraction,
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .daymarkPressFeedback(secondaryInteraction),
                            ) {
                                Text("Cancel", style = MaterialTheme.typography.labelLarge)
                            }
                        }

                        if (state.currentStage != AddTaskStage.REMINDER) {
                            Button(
                                onClick = {
                                    if (state.currentStage == AddTaskStage.DETAILS && state.title.isBlank()) {
                                        titleShakeSignal++
                                    } else {
                                        dismissKeyboard()
                                    }
                                    viewModel.goToNextStage()
                                },
                                interactionSource = primaryInteraction,
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .daymarkPressFeedback(primaryInteraction),
                            ) {
                                Text("Next", style = MaterialTheme.typography.labelLarge)
                            }
                        } else {
                            Button(
                                onClick = viewModel::saveTask,
                                enabled = !state.isSaving,
                                interactionSource = primaryInteraction,
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .daymarkPressFeedback(primaryInteraction, enabled = !state.isSaving),
                            ) {
                                Text(
                                    text = if (state.isSaving) "Saving..." else "Save Task",
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StackedStageIndicator(
    currentStage: AddTaskStage,
    onStageClick: (AddTaskStage) -> Unit,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = LocalReducedMotion.current
    val stageProgress by animateFloatAsState(
        targetValue = (currentStage.index + 1) / AddTaskStage.entries.size.toFloat(),
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            spring(
                dampingRatio = 0.82f,
                stiffness = Spring.StiffnessMediumLow,
            )
        },
        label = "addTaskStageProgress",
    )
    val pulseAlpha = if (!reducedMotion && stageProgress > 0.02f && stageProgress < 0.99f) {
        val infiniteTransition = rememberInfiniteTransition(label = "stageProgressPulse")
        val alpha by infiniteTransition.animateFloat(
            initialValue = 0.15f,
            targetValue = 0.55f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = DaymarkMotionTokens.EaseStandard),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "stageProgressPulseAlpha",
        )
        alpha
    } else {
        0f
    }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val pulseColor = MaterialTheme.colorScheme.onPrimary
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape),
        ) {
            LinearProgressIndicator(
                progress = { stageProgress },
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerLow,
            )
            if (pulseAlpha > 0f) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val edgeX = stageProgress.coerceIn(0f, 1f) * size.width
                    val glowWidth = 18.dp.toPx().coerceAtMost(edgeX)
                    if (glowWidth > 1f) {
                        drawRect(
                            brush = androidx.compose.ui.graphics.Brush.horizontalGradient(
                                colors = listOf(
                                    androidx.compose.ui.graphics.Color.Transparent,
                                    pulseColor.copy(alpha = pulseAlpha),
                                ),
                                startX = edgeX - glowWidth,
                                endX = edgeX,
                            ),
                            topLeft = androidx.compose.ui.geometry.Offset(edgeX - glowWidth, 0f),
                            size = androidx.compose.ui.geometry.Size(glowWidth, size.height),
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            AddTaskStage.entries.forEach { stage ->
                val isCurrent = stage == currentStage
                val isCompleted = stage.index < currentStage.index
                val interactionSource = remember { MutableInteractionSource() }
                val containerColor by animateColorAsState(
                    targetValue = when {
                        isCurrent -> MaterialTheme.colorScheme.primary
                        isCompleted -> MaterialTheme.colorScheme.surfaceContainerLow
                        else -> MaterialTheme.colorScheme.surfaceContainerLowest
                    },
                    animationSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                    label = "stageChipBg_${stage.name}",
                )
                val borderColor by animateColorAsState(
                    targetValue = if (isCurrent || isCompleted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    animationSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                    label = "stageChipBorder_${stage.name}",
                )
                val labelColor by animateColorAsState(
                    targetValue = when {
                        isCurrent -> MaterialTheme.colorScheme.onPrimary
                        isCompleted -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    animationSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                    label = "stageChipLabel_${stage.name}",
                )
                val badgeContainerColor by animateColorAsState(
                    targetValue = when {
                        isCurrent -> MaterialTheme.colorScheme.onPrimary
                        isCompleted -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    animationSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                    label = "stageBadgeBg_${stage.name}",
                )
                val badgeContentColor by animateColorAsState(
                    targetValue = when {
                        isCurrent -> MaterialTheme.colorScheme.primary
                        isCompleted -> MaterialTheme.colorScheme.onPrimary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    animationSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                    label = "stageBadgeContent_${stage.name}",
                )
                val shape = CircleShape
                val statusLabel = when {
                    isCurrent -> "current step"
                    isCompleted -> "completed"
                    else -> "upcoming"
                }
                Surface(
                    shape = shape,
                    color = containerColor,
                    modifier = Modifier
                        .weight(1f)
                        .daymarkPressFeedback(interactionSource)
                        .daymarkPointerHoverOverlay(interactionSource = interactionSource, shape = shape)
                        .semantics(mergeDescendants = true) {
                            selected = isCurrent
                            contentDescription = "Step ${stage.index + 1} of ${AddTaskStage.entries.size}: ${stage.shortTitle}, $statusLabel"
                        }
                        .clickable(
                            interactionSource = interactionSource,
                            indication = LocalIndication.current,
                        ) { onStageClick(stage) },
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
                                .background(badgeContainerColor),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isCompleted) {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = null,
                                    tint = badgeContentColor,
                                    modifier = Modifier.size(14.dp),
                                )
                            } else {
                                Text(
                                    text = "${stage.index + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = badgeContentColor,
                                    maxLines = 1,
                                )
                            }
                        }
                        Text(
                            text = stage.shortTitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = labelColor,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        AnimatedContent(
            targetState = currentStage.heading,
            transitionSpec = {
                if (reducedMotion) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    fadeIn(DaymarkMotionTokens.specSmall(false)) togetherWith
                        fadeOut(DaymarkMotionTokens.specMicro(false))
                }
            },
            label = "stageHeadingTransition",
        ) { headingText ->
            Text(
                text = headingText,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun StageDetailsPage(
    state: AddTaskUiState,
    externalShakeSignal: Int,
    onTitleChange: (String) -> Unit,
    onDescriptionChange: (String) -> Unit,
) {
    var titleErrorShakeTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(state.titleError) {
        if (state.titleError != null) {
            titleErrorShakeTick++
        }
    }
    val layoutSpec = rememberDaymarkLayoutSpec()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = layoutSpec.horizontalGutter, vertical = DaymarkSpacing.GutterSm),
        verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterMd),
    ) {
        DaymarkSectionCard {
            Box(modifier = Modifier.daymarkValidationShake(titleErrorShakeTick + externalShakeSignal)) {
                DaymarkTextField(
                    value = state.title,
                    onValueChange = onTitleChange,
                    label = "Task Title",
                    placeholder = "e.g., Draft Q1 architecture notes",
                    required = true,
                    isError = state.titleError != null,
                    supportingText = state.titleError,
                )
            }
            DaymarkTextField(
                value = state.description,
                onValueChange = onDescriptionChange,
                label = "Description (Optional)",
                placeholder = "Add context, links, or checklist notes...",
                singleLine = false,
                minLines = 4,
            )
        }
        Text(
            text = "Swipe left or tap Next to choose Eisenhower priority.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun StagePriorityPage(
    state: AddTaskUiState,
    onSelectPriority: (EisenhowerPriority) -> Unit,
) {
    val layoutSpec = rememberDaymarkLayoutSpec()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = layoutSpec.horizontalGutter, vertical = DaymarkSpacing.GutterSm),
        verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Choose how urgent and important this task is",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
            )
            Text(
                text = "1 of 4",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        EisenhowerPrioritySelector(
            selectedPriority = state.priority,
            onPrioritySelected = onSelectPriority,
        )
    }
}

@Composable
private fun StageScheduleRecurrencePage(
    state: AddTaskUiState,
    onSelectDate: (LocalDate) -> Unit,
    onSelectStartTime: (LocalTime?) -> Unit,
    onSelectEndTime: (LocalTime?) -> Unit,
    onSelectDueTime: (LocalTime?) -> Unit,
    onRepeatToggle: (Boolean) -> Unit,
    onSelectFrequency: (RecurrenceFrequency) -> Unit,
    onToggleWeekday: (DayOfWeek) -> Unit,
    onSelectDayOfMonth: (Int) -> Unit,
    onLastDayOfMonthToggle: (Boolean) -> Unit,
) {
    var showDatePicker by remember { mutableStateOf(false) }
    var activeTimePicker by rememberSaveable { mutableStateOf<ActiveTimePickerTarget?>(null) }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val dismissKeyboard: () -> Unit = {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }

    LaunchedEffect(Unit) {
        dismissKeyboard()
    }

    val layoutSpec = rememberDaymarkLayoutSpec()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = layoutSpec.horizontalGutter, vertical = DaymarkSpacing.GutterSm),
        verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterMd),
    ) {
        DaymarkSectionCard {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.CalendarToday,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Date & Time",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            // Due Date Picker Trigger
            PickerFieldButton(
                label = "Due Date",
                valueText = state.dueDate.format(DateFormat),
                onClick = {
                    dismissKeyboard()
                    showDatePicker = true
                },
            )

            // Quick date chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val baseDate = LocalDate.now()
                DaymarkSelectableChip(
                    label = "Today",
                    selected = state.dueDate == baseDate,
                    onClick = { onSelectDate(baseDate) },
                    modifier = Modifier.weight(1f),
                )
                DaymarkSelectableChip(
                    label = "Tomorrow",
                    selected = state.dueDate == baseDate.plusDays(1),
                    onClick = { onSelectDate(baseDate.plusDays(1)) },
                    modifier = Modifier.weight(1f),
                )
                DaymarkSelectableChip(
                    label = "Pick Date",
                    selected = false,
                    onClick = { showDatePicker = true },
                    modifier = Modifier.weight(1f),
                )
            }

            // Due Time (Determines deadline)
            PickerFieldButton(
                label = "Due Time (Determines Deadline · Optional)",
                valueText = state.dueTime?.format(TimeFormat) ?: "All-day (expires midnight)",
                onClick = { activeTimePicker = ActiveTimePickerTarget.DUE_TIME },
            )

            // Informational Start & End Time-Block fields
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
            ) {
                PickerFieldButton(
                    label = "Start Time (Block)",
                    valueText = state.startTime?.format(TimeFormat) ?: "Not set",
                    onClick = { activeTimePicker = ActiveTimePickerTarget.START_TIME },
                    modifier = Modifier.weight(1f),
                )
                PickerFieldButton(
                    label = "End Time (Block)",
                    valueText = state.endTime?.format(TimeFormat) ?: "Not set",
                    onClick = { activeTimePicker = ActiveTimePickerTarget.END_TIME },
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
                onRepeatToggle = onRepeatToggle,
                onSelectFrequency = onSelectFrequency,
                onToggleWeekday = onToggleWeekday,
                onSelectDayOfMonth = onSelectDayOfMonth,
                onLastDayOfMonthToggle = onLastDayOfMonthToggle,
            )
        }
    }

    if (showDatePicker) {
        DaymarkDatePickerDialog(
            initialDate = state.dueDate,
            onDateSelected = onSelectDate,
            onDismiss = { showDatePicker = false },
        )
    }

    activeTimePicker?.let { target ->
        androidx.compose.runtime.key(target) {
            when (target) {
                ActiveTimePickerTarget.DUE_TIME -> DaymarkTimePickerDialog(
                    title = "Select Due Time",
                    initialTime = state.dueTime ?: LocalTime.of(17, 0),
                    onTimeSelected = { picked ->
                        if (activeTimePicker == ActiveTimePickerTarget.DUE_TIME) {
                            onSelectDueTime(picked)
                            activeTimePicker = null
                        }
                    },
                    onClear = { onSelectDueTime(null) },
                    onDismiss = { activeTimePicker = null },
                )
                ActiveTimePickerTarget.START_TIME -> DaymarkTimePickerDialog(
                    title = "Select Start Time (Block)",
                    initialTime = state.startTime ?: LocalTime.of(9, 0),
                    onTimeSelected = { picked ->
                        if (activeTimePicker == ActiveTimePickerTarget.START_TIME) {
                            val shouldOpenEnd = state.endTime == null
                            onSelectStartTime(picked)
                            activeTimePicker = if (shouldOpenEnd) ActiveTimePickerTarget.END_TIME else null
                        }
                    },
                    onClear = { onSelectStartTime(null) },
                    onDismiss = { activeTimePicker = null },
                )
                ActiveTimePickerTarget.END_TIME -> {
                    val suggestedEnd = state.endTime
                        ?: state.startTime?.let { start ->
                            if (start.hour < 23) start.plusHours(1) else LocalTime.of(23, 59)
                        }
                        ?: LocalTime.of(10, 0)
                    DaymarkTimePickerDialog(
                        title = "Select End Time (Block)",
                        initialTime = suggestedEnd,
                        onTimeSelected = { picked ->
                            if (activeTimePicker == ActiveTimePickerTarget.END_TIME) {
                                onSelectEndTime(picked)
                                activeTimePicker = null
                            }
                        },
                        onClear = { onSelectEndTime(null) },
                        onDismiss = { activeTimePicker = null },
                    )
                }
            }
        }
    }
}

@Composable
private fun PickerFieldButton(
    label: String,
    valueText: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val interactionSource = remember { MutableInteractionSource() }
        val shape = RoundedCornerShape(12.dp)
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
                    text = valueText,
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

@Composable
private fun StageReminderSavePage(
    state: AddTaskUiState,
    onReminderToggle: (Boolean) -> Unit,
    onSelectLeadTime: (ReminderLeadTime) -> Unit,
) {
    val layoutSpec = rememberDaymarkLayoutSpec()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = layoutSpec.horizontalGutter, vertical = DaymarkSpacing.GutterSm),
        verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterMd),
    ) {
        DaymarkSectionCard {
            LocalReminderConfigurationContent(
                reminderEnabled = state.reminderEnabled,
                selectedLeadTime = state.reminderLeadTime,
                onReminderToggle = onReminderToggle,
                onSelectLeadTime = onSelectLeadTime,
                hasDueTime = state.dueTime != null,
            )
            if (state.reminderEnabled) {
                Text(
                    text = "Scheduled locally on this device via Android AlarmManager. Permissions and defaults can be reviewed in Notification Settings.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        DaymarkSectionCard {
            Text(
                text = "Review Task",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = state.title.ifBlank { "(No title entered yet)" },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (state.description.isNotBlank()) {
                Text(
                    text = state.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            PriorityBadge(priority = state.priority)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Schedule",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "${state.dueDate.format(DateFormat)} · ${state.dueTime?.format(TimeFormat) ?: "All-day"}",
                    style = DaymarkMonoTextStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Recurrence",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val recurrenceSummary = when {
                    !state.repeatEnabled -> "One-time"
                    state.recurrenceFrequency == RecurrenceFrequency.WEEKLY ->
                        "Weekly (${state.selectedWeekdays.sortedBy { it.value }.joinToString(",") { it.name.take(3) }})"
                    state.recurrenceFrequency == RecurrenceFrequency.MONTHLY ->
                        if (state.isLastDayOfMonth) "Monthly (Last day)" else "Monthly (Day ${state.dayOfMonth})"
                    else -> state.recurrenceFrequency.label
                }
                Text(
                    text = recurrenceSummary,
                    style = DaymarkMonoTextStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
