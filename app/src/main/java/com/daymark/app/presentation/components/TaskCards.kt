package com.daymark.app.presentation.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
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
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.TaskItem
import com.daymark.app.presentation.motion.DaymarkMotionTokens
import com.daymark.app.presentation.motion.DaymarkParticleBurst
import com.daymark.app.presentation.motion.LocalReducedMotion
import com.daymark.app.presentation.motion.daymarkPointerHoverOverlay
import com.daymark.app.presentation.motion.daymarkPressFeedback
import com.daymark.app.presentation.theme.DaymarkBorders
import com.daymark.app.presentation.theme.DaymarkCountdownTextStyle
import com.daymark.app.presentation.theme.DaymarkMonoTextStyle
import com.daymark.app.presentation.theme.DaymarkNumericStatStyle
import com.daymark.app.presentation.theme.DaymarkRadii
import com.daymark.app.presentation.theme.DaymarkSizes
import com.daymark.app.presentation.theme.DaymarkSpacing
import com.daymark.app.presentation.theme.LocalDaymarkColors
import com.daymark.app.presentation.theme.rememberDaymarkLayoutSpec
import java.time.format.DateTimeFormatter

private val CardDateFormatter = DateTimeFormatter.ofPattern("MMM d")
private val CardTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val TaskCardShape = RoundedCornerShape(DaymarkRadii.Lg)

@Immutable
data class DashboardTaskCardModel(
    val id: String,
    val title: String,
    val priority: EisenhowerPriority,
    val dueDateTimeLabel: String,
    val isRecurringOccurrence: Boolean,
    val isLate: Boolean = false,
    val countdownLabel: String? = null,
    val isCountdownOverdue: Boolean = false,
    val isCountdownLate: Boolean = false,
    val completedAtSubtitle: String? = null,
    val completedLate: Boolean = false,
)

@Composable
fun DailyProgressSummaryCard(
    scheduledTodayCount: Int,
    completedTodayCount: Int,
    pendingTodayCount: Int,
    overdueCount: Int,
    completionPercent: Int,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalDaymarkColors.current
    val reducedMotion = LocalReducedMotion.current
    val layoutSpec = rememberDaymarkLayoutSpec()
    val targetFraction = (completionPercent.coerceIn(0, 100)) / 100f
    val animatedProgress by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            spring(
                dampingRatio = 0.82f,
                stiffness = Spring.StiffnessMediumLow,
            )
        },
        label = "dailyProgressBar",
    )
    val pulseAlpha = if (!reducedMotion && animatedProgress > 0.02f && animatedProgress < 0.99f) {
        val infiniteTransition = rememberInfiniteTransition(label = "dailyProgressPulse")
        val alpha by infiniteTransition.animateFloat(
            initialValue = 0.15f,
            targetValue = 0.55f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = DaymarkMotionTokens.EaseStandard),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "dailyProgressPulseAlpha",
        )
        alpha
    } else {
        0f
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(if (layoutSpec.isCompact) 14.dp else DaymarkSpacing.GutterMd),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                ) {
                    Text(
                        text = "Daily Progress",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Today's scheduled completion (excludes overdue)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                ) {
                    AnimatedContent(
                        targetState = completionPercent,
                        transitionSpec = {
                            if (reducedMotion) {
                                EnterTransition.None togetherWith ExitTransition.None
                            } else {
                                val upward = targetState >= initialState
                                val enterSpec = spring<IntOffset>(
                                    dampingRatio = 0.85f,
                                    stiffness = Spring.StiffnessMedium,
                                )
                                (fadeIn(DaymarkMotionTokens.specSmall(false)) +
                                    slideInVertically(enterSpec) { h -> if (upward) h / 2 else -h / 2 }) togetherWith
                                    (fadeOut(DaymarkMotionTokens.specMicro(false)) +
                                        slideOutVertically(DaymarkMotionTokens.specMicro(false)) { h -> if (upward) -h / 2 else h / 2 }) using
                                    SizeTransform(clip = false)
                            }
                        },
                        label = "dailyPercentCount",
                    ) { pct ->
                        Text(
                            text = "$pct%",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            val pulseColor = MaterialTheme.colorScheme.onPrimary
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(CircleShape),
            ) {
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerLow,
                )
                if (pulseAlpha > 0f) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val edgeX = (animatedProgress.coerceIn(0f, 1f)) * size.width
                        val glowWidth = 22.dp.toPx().coerceAtMost(edgeX)
                        if (glowWidth > 1f) {
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    colors = listOf(Color.Transparent, pulseColor.copy(alpha = pulseAlpha)),
                                    startX = edgeX - glowWidth,
                                    endX = edgeX,
                                ),
                                topLeft = Offset(edgeX - glowWidth, 0f),
                                size = androidx.compose.ui.geometry.Size(glowWidth, size.height),
                            )
                        }
                    }
                }
            }

            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val useTwoByTwoGrid = maxWidth < 340.dp
                if (useTwoByTwoGrid) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            SummaryStatColumn(
                                label = "Scheduled",
                                value = scheduledTodayCount.toString(),
                                valueColor = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            SummaryStatColumn(
                                label = "Completed",
                                value = completedTodayCount.toString(),
                                valueColor = semantic.success,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            SummaryStatColumn(
                                label = "Pending",
                                value = pendingTodayCount.toString(),
                                valueColor = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.weight(1f),
                            )
                            SummaryStatColumn(
                                label = "Overdue",
                                value = overdueCount.toString(),
                                valueColor = MaterialTheme.colorScheme.error,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SummaryStatColumn(
                            label = "Scheduled",
                            value = scheduledTodayCount.toString(),
                            valueColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        SummaryStatColumn(
                            label = "Completed",
                            value = completedTodayCount.toString(),
                            valueColor = semantic.success,
                            modifier = Modifier.weight(1f),
                        )
                        SummaryStatColumn(
                            label = "Pending",
                            value = pendingTodayCount.toString(),
                            valueColor = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.weight(1f),
                        )
                        SummaryStatColumn(
                            label = "Overdue",
                            value = overdueCount.toString(),
                            valueColor = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryStatColumn(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = LocalReducedMotion.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AnimatedContent(
                targetState = value,
                transitionSpec = {
                    if (reducedMotion) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        val nextNum = targetState.toIntOrNull()
                        val prevNum = initialState.toIntOrNull()
                        val upward = if (nextNum != null && prevNum != null) nextNum >= prevNum else true
                        val rollSpec = spring<IntOffset>(
                            dampingRatio = 0.85f,
                            stiffness = Spring.StiffnessMedium,
                        )
                        (fadeIn(DaymarkMotionTokens.specSmall(false)) +
                            slideInVertically(rollSpec) { h -> if (upward) h / 2 else -h / 2 }) togetherWith
                            (fadeOut(DaymarkMotionTokens.specMicro(false)) +
                                slideOutVertically(DaymarkMotionTokens.specMicro(false)) { h -> if (upward) -h / 2 else h / 2 }) using
                            SizeTransform(clip = false)
                    }
                },
                label = "summaryStat_$label",
            ) { display ->
                Text(
                    text = display,
                    style = DaymarkNumericStatStyle,
                    color = valueColor,
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun TaskCard(
    task: TaskItem,
    isOverdue: Boolean,
    onToggleComplete: () -> Unit,
    onCardClick: () -> Unit,
    onMenuClick: () -> Unit,
    modifier: Modifier = Modifier,
    isLate: Boolean = false,
    countdownLabel: String? = null,
    isCountdownOverdue: Boolean = isOverdue,
    isCountdownLate: Boolean = isLate,
) {
    val dueLabel = remember(task.dueDate, task.dueTime) {
        val dateStr = task.dueDate.format(CardDateFormatter)
        val timeStr = task.dueTime?.let { " · ${it.format(CardTimeFormatter)}" } ?: " · No time"
        "$dateStr$timeStr"
    }
    TaskCardContent(
        title = task.title,
        priority = task.priority,
        dueDateTimeLabel = dueLabel,
        isRecurringOccurrence = task.isRecurringOccurrence,
        isOverdue = isOverdue,
        isLate = isLate,
        countdownLabel = countdownLabel,
        isCountdownOverdue = isCountdownOverdue,
        isCountdownLate = isCountdownLate,
        onToggleComplete = onToggleComplete,
        onCardClick = onCardClick,
        onMenuClick = onMenuClick,
        modifier = modifier,
    )
}

@Composable
fun DashboardTaskCard(
    card: DashboardTaskCardModel,
    isOverdue: Boolean,
    onToggleComplete: (String) -> Unit,
    onCardClick: (String) -> Unit,
    onMenuClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    onSwipeComplete: ((String) -> Unit)? = null,
    onSwipeArchive: ((String) -> Unit)? = null,
) {
    val toggleAction = remember(card.id, onToggleComplete) { { onToggleComplete(card.id) } }
    val cardAction = remember(card.id, onCardClick) { { onCardClick(card.id) } }
    val menuAction = remember(card.id, onMenuClick) { { onMenuClick(card.id) } }
    val swipeCompleteAction = remember(card.id, onSwipeComplete) {
        onSwipeComplete?.let { cb -> { cb(card.id) } }
    }
    val swipeArchiveAction = remember(card.id, onSwipeArchive) {
        onSwipeArchive?.let { cb -> { cb(card.id) } }
    }
    val content: @Composable (Modifier) -> Unit = { innerModifier ->
        TaskCardContent(
            title = card.title,
            priority = card.priority,
            dueDateTimeLabel = card.dueDateTimeLabel,
            isRecurringOccurrence = card.isRecurringOccurrence,
            isOverdue = isOverdue,
            isLate = card.isLate,
            countdownLabel = card.countdownLabel,
            isCountdownOverdue = card.isCountdownOverdue,
            isCountdownLate = card.isCountdownLate,
            onToggleComplete = toggleAction,
            onCardClick = cardAction,
            onMenuClick = menuAction,
            modifier = innerModifier,
        )
    }
    if (swipeCompleteAction != null || swipeArchiveAction != null) {
        SwipeableTaskCardContainer(
            onSwipeComplete = swipeCompleteAction,
            onSwipeArchive = swipeArchiveAction,
            modifier = modifier,
        ) {
            content(Modifier)
        }
    } else {
        content(modifier)
    }
}

@Composable
private fun SwipeableTaskCardContainer(
    onSwipeComplete: (() -> Unit)?,
    onSwipeArchive: (() -> Unit)?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val semantic = LocalDaymarkColors.current
    val reducedMotion = LocalReducedMotion.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val thresholdPx = with(density) { 96.dp.toPx() }
    val offsetX = remember { Animatable(0f) }
    var cardWidthPx by remember { mutableFloatStateOf(0f) }
    var isActionDispatched by remember { mutableStateOf(false) }

    val draggableState = rememberDraggableState { delta ->
        if (isActionDispatched) return@rememberDraggableState
        val minOffset = if (onSwipeArchive != null) -(cardWidthPx.takeIf { it > 0f } ?: (thresholdPx * 1.8f)) else 0f
        val maxOffset = if (onSwipeComplete != null) (cardWidthPx.takeIf { it > 0f } ?: (thresholdPx * 1.8f)) else 0f
        val next = (offsetX.value + delta).coerceIn(minOffset, maxOffset)
        scope.launch {
            offsetX.snapTo(next)
        }
    }

    val currentOffset = offsetX.value
    val swipeProgress = (abs(currentOffset) / thresholdPx).coerceIn(0f, 1.25f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { size -> cardWidthPx = size.width.toFloat() }
            .clip(TaskCardShape),
    ) {
        if (currentOffset > 0.5f) {
            val iconScale = if (reducedMotion) 1f else (0.78f + (swipeProgress.coerceAtMost(1f) * 0.28f))
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(semantic.successContainer.copy(alpha = (0.35f + swipeProgress * 0.55f).coerceAtMost(0.95f)))
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Icon(
                    imageVector = Icons.Outlined.CheckCircle,
                    contentDescription = "Complete task",
                    tint = semantic.success,
                    modifier = Modifier
                        .size(26.dp)
                        .graphicsLayer {
                            scaleX = iconScale
                            scaleY = iconScale
                        },
                )
            }
        } else if (currentOffset < -0.5f) {
            val iconScale = if (reducedMotion) 1f else (0.78f + (swipeProgress.coerceAtMost(1f) * 0.28f))
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = (0.35f + swipeProgress * 0.55f).coerceAtMost(0.95f)))
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Archive,
                    contentDescription = "Archive task",
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier
                        .size(26.dp)
                        .graphicsLayer {
                            scaleX = iconScale
                            scaleY = iconScale
                        },
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(currentOffset.roundToInt(), 0) }
                .draggable(
                    state = draggableState,
                    orientation = Orientation.Horizontal,
                    enabled = !isActionDispatched && (onSwipeComplete != null || onSwipeArchive != null),
                    onDragStopped = {
                        scope.launch {
                            val current = offsetX.value
                            when {
                                current >= thresholdPx && onSwipeComplete != null -> {
                                    isActionDispatched = true
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    try {
                                        if (!reducedMotion && cardWidthPx > 0f) {
                                            offsetX.animateTo(
                                                targetValue = cardWidthPx * 0.45f,
                                                animationSpec = tween(110, easing = DaymarkMotionTokens.EaseExit),
                                            )
                                        }
                                        onSwipeComplete()
                                    } finally {
                                        offsetX.snapTo(0f)
                                        isActionDispatched = false
                                    }
                                }
                                current <= -thresholdPx && onSwipeArchive != null -> {
                                    isActionDispatched = true
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    try {
                                        if (!reducedMotion && cardWidthPx > 0f) {
                                            offsetX.animateTo(
                                                targetValue = -cardWidthPx * 0.45f,
                                                animationSpec = tween(110, easing = DaymarkMotionTokens.EaseExit),
                                            )
                                        }
                                        onSwipeArchive()
                                    } finally {
                                        offsetX.snapTo(0f)
                                        isActionDispatched = false
                                    }
                                }
                                else -> {
                                    if (reducedMotion) {
                                        offsetX.snapTo(0f)
                                    } else {
                                        offsetX.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(
                                                dampingRatio = 0.78f,
                                                stiffness = Spring.StiffnessMedium,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    },
                ),
        ) {
            content()
        }
    }
}

@Composable
private fun TaskCardContent(
    title: String,
    priority: EisenhowerPriority,
    dueDateTimeLabel: String,
    isRecurringOccurrence: Boolean,
    isOverdue: Boolean,
    isLate: Boolean = false,
    countdownLabel: String?,
    isCountdownOverdue: Boolean,
    isCountdownLate: Boolean = false,
    onToggleComplete: () -> Unit,
    onCardClick: () -> Unit,
    onMenuClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalDaymarkColors.current
    val cardColor = when {
        isOverdue -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)
        isLate -> semantic.warningContainer.copy(alpha = 0.25f)
        else -> MaterialTheme.colorScheme.surfaceContainerLowest
    }
    val dateColor = when {
        isOverdue -> MaterialTheme.colorScheme.error
        isLate -> semantic.warning
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val ringColor = when {
        isOverdue -> MaterialTheme.colorScheme.error
        isLate -> semantic.warning
        priority == EisenhowerPriority.IMPORTANT_URGENT -> MaterialTheme.colorScheme.error.copy(alpha = 0.85f)
        priority == EisenhowerPriority.IMPORTANT_NOT_URGENT -> MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
        priority == EisenhowerPriority.NOT_IMPORTANT_URGENT -> semantic.warning.copy(alpha = 0.85f)
        else -> MaterialTheme.colorScheme.outline
    }

    val cardInteractionSource = remember { MutableInteractionSource() }
    val completeInteractionSource = remember { MutableInteractionSource() }
    val menuInteractionSource = remember { MutableInteractionSource() }
    var completeBurstTick by remember { mutableStateOf(0) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .daymarkPressFeedback(
                interactionSource = cardInteractionSource,
                pressedScale = DaymarkMotionTokens.CARD_PRESS_SCALE,
            )
            .clip(TaskCardShape)
            .background(cardColor, TaskCardShape)
            .daymarkPointerHoverOverlay(
                interactionSource = cardInteractionSource,
                shape = TaskCardShape,
            )
            .clickable(
                interactionSource = cardInteractionSource,
                indication = androidx.compose.foundation.LocalIndication.current,
                onClick = onCardClick,
            )
            .padding(
                start = DaymarkSpacing.GutterSm,
                end = DaymarkSpacing.GutterSm,
                top = 12.dp,
                bottom = 12.dp,
            ),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterXs),
    ) {
        Box(
            modifier = Modifier
                .size(DaymarkSizes.TouchTargetMin)
                .daymarkPressFeedback(
                    interactionSource = completeInteractionSource,
                    pressedScale = DaymarkMotionTokens.ICON_PRESS_SCALE,
                )
                .clip(CircleShape)
                .daymarkPointerHoverOverlay(
                    interactionSource = completeInteractionSource,
                    shape = CircleShape,
                    hoverColor = ringColor.copy(alpha = 0.12f),
                )
                .semantics {
                    contentDescription = "Mark $title complete"
                    role = Role.Checkbox
                    toggleableState = ToggleableState.Off
                }
                .clickable(
                    interactionSource = completeInteractionSource,
                    indication = androidx.compose.foundation.LocalIndication.current,
                    onClick = {
                        completeBurstTick++
                        onToggleComplete()
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .border(2.dp, ringColor, CircleShape),
            )
            DaymarkParticleBurst(
                triggerKey = completeBurstTick.takeIf { it > 0 },
                color = semantic.success,
                modifier = Modifier.matchParentSize(),
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .daymarkPressFeedback(
                            interactionSource = menuInteractionSource,
                            pressedScale = DaymarkMotionTokens.ICON_PRESS_SCALE,
                        )
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = menuInteractionSource,
                            indication = androidx.compose.foundation.LocalIndication.current,
                            onClick = onMenuClick,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MoreVert,
                        contentDescription = "Task actions for $title",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            CompactTagWrapRow(
                horizontalSpacing = DaymarkSpacing.GutterSm,
                verticalSpacing = 4.dp,
            ) {
                PriorityBadge(priority = priority)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = dueDateTimeLabel,
                        style = DaymarkMonoTextStyle,
                        color = dateColor,
                    )
                    if (isRecurringOccurrence) {
                        Icon(
                            imageVector = Icons.Outlined.Repeat,
                            contentDescription = "Recurring task",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
                if (!countdownLabel.isNullOrBlank()) {
                    DeadlineCountdownBadge(
                        label = countdownLabel,
                        isOverdue = isCountdownOverdue,
                        isLate = isCountdownLate,
                    )
                }
            }
        }
    }
}

@Composable
fun DeadlineCountdownBadge(
    label: String,
    isOverdue: Boolean,
    modifier: Modifier = Modifier,
    isLate: Boolean = false,
) {
    val semantic = LocalDaymarkColors.current
    val containerColor = when {
        isOverdue -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
        isLate -> semantic.warningContainer.copy(alpha = 0.7f)
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = when {
        isOverdue -> MaterialTheme.colorScheme.error
        isLate -> semantic.warning
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = CircleShape,
        color = containerColor,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Schedule,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(DaymarkSizes.IconXs),
            )
            Text(
                text = label,
                style = DaymarkCountdownTextStyle,
                color = contentColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun CompletedTaskCard(
    task: TaskItem,
    onUndo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val subtitle = remember(task.completedAtLabel, task.completedLate) {
        if (task.completedAtLabel.isNullOrBlank()) {
            null
        } else {
            val suffix = if (task.completedLate) " · Late" else ""
            "Done at ${task.completedAtLabel}$suffix"
        }
    }
    CompletedTaskCardContent(
        title = task.title,
        priority = task.priority,
        completedAtSubtitle = subtitle,
        completedLate = task.completedLate,
        onUndo = onUndo,
        modifier = modifier,
    )
}

@Composable
fun DashboardCompletedTaskCard(
    card: DashboardTaskCardModel,
    onUndo: (String) -> Unit,
    modifier: Modifier = Modifier,
    animateReveal: Boolean = false,
) {
    val undoAction = remember(card.id, onUndo) { { onUndo(card.id) } }
    CompletedTaskCardContent(
        title = card.title,
        priority = card.priority,
        completedAtSubtitle = card.completedAtSubtitle,
        completedLate = card.completedLate,
        onUndo = undoAction,
        animateReveal = animateReveal,
        modifier = modifier,
    )
}

@Composable
private fun CompletedTaskCardContent(
    title: String,
    priority: EisenhowerPriority,
    completedAtSubtitle: String?,
    completedLate: Boolean,
    onUndo: () -> Unit,
    animateReveal: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalDaymarkColors.current
    val reducedMotion = LocalReducedMotion.current
    val checkScale = remember { Animatable(if (animateReveal && !reducedMotion) 0.78f else 1f) }
    val cardAlpha = remember { Animatable(if (animateReveal && !reducedMotion) 0.65f else 1f) }
    LaunchedEffect(animateReveal, reducedMotion) {
        if (animateReveal && !reducedMotion) {
            checkScale.animateTo(1f, DaymarkMotionTokens.springSubtleFloat(false))
            cardAlpha.animateTo(1f, DaymarkMotionTokens.specCelebration(false))
        } else {
            checkScale.snapTo(1f)
            cardAlpha.snapTo(1f)
        }
    }
    val undoInteractionSource = remember { MutableInteractionSource() }
    val checkUndoInteractionSource = remember { MutableInteractionSource() }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = cardAlpha.value }
            .clip(TaskCardShape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.72f), TaskCardShape)
            .padding(DaymarkSpacing.GutterMd),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
    ) {
        Box(
            modifier = Modifier
                .size(DaymarkSizes.TouchTargetMin)
                .daymarkPressFeedback(
                    interactionSource = checkUndoInteractionSource,
                    pressedScale = DaymarkMotionTokens.ICON_PRESS_SCALE,
                )
                .clip(CircleShape)
                .daymarkPointerHoverOverlay(
                    interactionSource = checkUndoInteractionSource,
                    shape = CircleShape,
                    hoverColor = semantic.success.copy(alpha = 0.12f),
                )
                .semantics {
                    contentDescription = "Restore $title to incomplete"
                    role = Role.Checkbox
                    toggleableState = ToggleableState.On
                }
                .clickable(
                    interactionSource = checkUndoInteractionSource,
                    indication = androidx.compose.foundation.LocalIndication.current,
                    onClick = onUndo,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .graphicsLayer {
                        val s = checkScale.value
                        scaleX = s
                        scaleY = s
                    }
                    .clip(CircleShape)
                    .background(semantic.success),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = null,
                    tint = semantic.onSuccess,
                    modifier = Modifier.size(15.dp),
                )
            }
            DaymarkParticleBurst(
                triggerKey = if (animateReveal) title else null,
                color = semantic.success,
                modifier = Modifier.matchParentSize(),
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    textDecoration = TextDecoration.LineThrough,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onUndo,
                    interactionSource = undoInteractionSource,
                    modifier = Modifier
                        .height(28.dp)
                        .daymarkPressFeedback(
                            interactionSource = undoInteractionSource,
                            pressedScale = DaymarkMotionTokens.BUTTON_PRESS_SCALE,
                        ),
                ) {
                    Text(
                        text = "Undo",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            CompactTagWrapRow(
                horizontalSpacing = DaymarkSpacing.GutterSm,
                verticalSpacing = 4.dp,
            ) {
                PriorityBadge(priority = priority)
                if (!completedAtSubtitle.isNullOrBlank()) {
                    Text(
                        text = completedAtSubtitle,
                        style = DaymarkMonoTextStyle,
                        color = if (completedLate) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactTagWrapRow(
    horizontalSpacing: Dp,
    verticalSpacing: Dp,
    content: @Composable () -> Unit,
) {
    Layout(content = content) { measurables, constraints ->
        val hGap = horizontalSpacing.roundToPx()
        val vGap = verticalSpacing.roundToPx()
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(childConstraints) }
        val maxWidth = constraints.maxWidth
        val xs = IntArray(placeables.size)
        val ys = IntArray(placeables.size)

        var cursorX = 0
        var cursorY = 0
        var rowHeight = 0
        var totalWidth = 0

        for (i in placeables.indices) {
            val p = placeables[i]
            if (cursorX > 0 && cursorX + p.width > maxWidth) {
                cursorX = 0
                cursorY += rowHeight + vGap
                rowHeight = 0
            }
            xs[i] = cursorX
            ys[i] = cursorY
            cursorX += p.width + hGap
            rowHeight = maxOf(rowHeight, p.height)
            totalWidth = maxOf(totalWidth, cursorX - hGap)
        }
        val totalHeight = (cursorY + rowHeight).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(totalWidth.coerceIn(constraints.minWidth, maxWidth), totalHeight) {
            for (i in placeables.indices) {
                placeables[i].placeRelative(xs[i], ys[i])
            }
        }
    }
}
