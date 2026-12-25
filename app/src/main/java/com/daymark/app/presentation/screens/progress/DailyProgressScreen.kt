package com.daymark.app.presentation.screens.progress

import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.daymark.app.presentation.components.DaymarkSectionCard
import com.daymark.app.presentation.components.DaymarkSubScreenHeader
import com.daymark.app.presentation.theme.DaymarkMonoTextStyle
import com.daymark.app.presentation.theme.DaymarkBorders
import com.daymark.app.presentation.theme.DaymarkNumericStatStyle
import com.daymark.app.presentation.theme.DaymarkRadii
import com.daymark.app.presentation.theme.DaymarkSpacing
import com.daymark.app.presentation.theme.LocalDaymarkColors
import com.daymark.app.presentation.theme.rememberDaymarkLayoutSpec

@Composable
fun DailyProgressScreen(
    viewModel: DailyProgressViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DailyProgressContent(
        state = state,
        onBack = onBack,
        modifier = modifier,
    )
}

@Composable
fun DailyProgressContent(
    state: DailyProgressUiState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalDaymarkColors.current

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
                title = "Daily Progress",
                subtitle = "Local SQLite history",
                onBackClick = onBack,
            )

            val layoutSpec = rememberDaymarkLayoutSpec()
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter,
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxHeight()
                        .widthIn(max = layoutSpec.maxContentWidth)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(
                        horizontal = layoutSpec.horizontalGutter,
                        vertical = DaymarkSpacing.GutterMd,
                    ),
                    verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterLg),
                ) {
                item {
                    DaymarkSectionCard {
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
                                val reducedMotion = com.daymark.app.presentation.motion.LocalReducedMotion.current
                                Text(
                                    text = "TODAY'S COMPLETION",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                androidx.compose.animation.AnimatedContent(
                                    targetState = state.todayCompletionPercent,
                                    transitionSpec = {
                                        if (reducedMotion) {
                                            androidx.compose.animation.ContentTransform(
                                                androidx.compose.animation.EnterTransition.None,
                                                androidx.compose.animation.ExitTransition.None,
                                            )
                                        } else {
                                            val upward = targetState >= initialState
                                            val rollSpec = androidx.compose.animation.core.spring<androidx.compose.ui.unit.IntOffset>(
                                                dampingRatio = 0.85f,
                                                stiffness = androidx.compose.animation.core.Spring.StiffnessMedium,
                                            )
                                            androidx.compose.animation.ContentTransform(
                                                targetContentEnter = androidx.compose.animation.fadeIn(
                                                    com.daymark.app.presentation.motion.DaymarkMotionTokens.specSmall(false),
                                                ) + androidx.compose.animation.slideInVertically(rollSpec) { h ->
                                                    if (upward) h / 2 else -h / 2
                                                },
                                                initialContentExit = androidx.compose.animation.fadeOut(
                                                    com.daymark.app.presentation.motion.DaymarkMotionTokens.specMicro(false),
                                                ) + androidx.compose.animation.slideOutVertically(
                                                    com.daymark.app.presentation.motion.DaymarkMotionTokens.specMicro(false),
                                                ) { h ->
                                                    if (upward) -h / 2 else h / 2
                                                },
                                                sizeTransform = androidx.compose.animation.SizeTransform(clip = false),
                                            )
                                        }
                                    },
                                    label = "todayCompletionRolling",
                                ) { pct ->
                                    Text(
                                        text = "$pct%",
                                        style = MaterialTheme.typography.displayMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                            ) {
                                Text(
                                    text = state.dateBadge,
                                    style = DaymarkMonoTextStyle,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
                            ) {
                                SnapshotTile(
                                    label = "Scheduled Today",
                                    value = state.scheduledTodayCount.toString(),
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                SnapshotTile(
                                    label = "Completed",
                                    value = state.completedTodayCount.toString(),
                                    containerColor = semantic.successContainer.copy(alpha = 0.6f),
                                    contentColor = semantic.onSuccessContainer,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
                            ) {
                                SnapshotTile(
                                    label = "Pending",
                                    value = state.pendingTodayCount.toString(),
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                SnapshotTile(
                                    label = "Missed Deadlines",
                                    value = state.missedTodayCount.toString(),
                                    containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }

                        if (state.priorDayOverdueCompletedTodayCount > 0) {
                            Text(
                                text = "Also completed ${state.priorDayOverdueCompletedTodayCount} prior-day overdue task(s) today (tracked in Strict Tracking without inflating Today's %).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // 7-Day Performance Compose Bar Chart
                item {
                    DaymarkSectionCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "7-Day Performance",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Avg ${state.sevenDayAveragePercent}%",
                                style = DaymarkMonoTextStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        val reducedMotion = com.daymark.app.presentation.motion.LocalReducedMotion.current
                        var barsRevealed by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(reducedMotion) }
                        androidx.compose.runtime.LaunchedEffect(reducedMotion) {
                            barsRevealed = true
                        }
                        val pulseTransition = androidx.compose.animation.core.rememberInfiniteTransition(label = "barEdgePulse")
                        val barPulseAlpha by pulseTransition.animateFloat(
                            initialValue = 0.12f,
                            targetValue = 0.48f,
                            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                                animation = androidx.compose.animation.core.tween(
                                    durationMillis = 1300,
                                    easing = com.daymark.app.presentation.motion.DaymarkMotionTokens.EaseStandard,
                                ),
                                repeatMode = androidx.compose.animation.core.RepeatMode.Reverse,
                            ),
                            label = "barEdgePulseAlpha",
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(144.dp)
                                .padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            state.sevenDayBars.forEachIndexed { index, bar ->
                                val barColor = when {
                                    !bar.hasTasks -> MaterialTheme.colorScheme.surfaceContainerHigh
                                    bar.isToday -> MaterialTheme.colorScheme.primaryContainer
                                    bar.isLow -> MaterialTheme.colorScheme.secondary
                                    else -> MaterialTheme.colorScheme.primary
                                }
                                val targetFraction = when {
                                    !bar.hasTasks -> 0.04f
                                    bar.barFraction <= 0f -> 0.08f
                                    else -> bar.barFraction
                                }
                                val animatedFraction by androidx.compose.animation.core.animateFloatAsState(
                                    targetValue = if (barsRevealed) targetFraction else 0.02f,
                                    animationSpec = if (reducedMotion) {
                                        androidx.compose.animation.core.snap()
                                    } else {
                                        androidx.compose.animation.core.spring(
                                            dampingRatio = 0.82f,
                                            stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow,
                                        )
                                    },
                                    label = "sevenDayBar_$index",
                                )
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Bottom,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth(),
                                        contentAlignment = Alignment.BottomCenter,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .fillMaxHeight(animatedFraction)
                                                .clip(CircleShape)
                                                .background(barColor),
                                        ) {
                                            if (!reducedMotion && bar.hasTasks && bar.isToday && animatedFraction > 0.08f) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(6.dp)
                                                        .align(Alignment.TopCenter)
                                                        .background(
                                                            MaterialTheme.colorScheme.primary.copy(alpha = barPulseAlpha),
                                                        ),
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = bar.dayInitial,
                                        style = DaymarkMonoTextStyle,
                                        color = if (bar.isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                // Weekly & Monthly Summaries
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
                    ) {
                        SummaryPeriodCard(
                            periodLabel = "THIS WEEK",
                            ratio = state.weekRatioText,
                            rateText = "${state.weekCompletionPercent}% completed",
                            rateColor = semantic.success,
                            modifier = Modifier.weight(1f),
                        )
                        SummaryPeriodCard(
                            periodLabel = state.monthLabel,
                            ratio = state.monthRatioText,
                            rateText = "${state.monthCompletionPercent}% completed",
                            rateColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun SnapshotTile(
    label: String,
    value: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = com.daymark.app.presentation.motion.LocalReducedMotion.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor,
            )
            androidx.compose.animation.AnimatedContent(
                targetState = value,
                transitionSpec = {
                    if (reducedMotion) {
                        androidx.compose.animation.ContentTransform(
                            targetContentEnter = androidx.compose.animation.EnterTransition.None,
                            initialContentExit = androidx.compose.animation.ExitTransition.None,
                        )
                    } else {
                        val nextNum = targetState.toIntOrNull()
                        val prevNum = initialState.toIntOrNull()
                        val upward = if (nextNum != null && prevNum != null) nextNum >= prevNum else true
                        val rollSpec = androidx.compose.animation.core.spring<androidx.compose.ui.unit.IntOffset>(
                            dampingRatio = 0.85f,
                            stiffness = androidx.compose.animation.core.Spring.StiffnessMedium,
                        )
                        androidx.compose.animation.ContentTransform(
                            targetContentEnter = androidx.compose.animation.fadeIn(
                                com.daymark.app.presentation.motion.DaymarkMotionTokens.specSmall(false),
                            ) + androidx.compose.animation.slideInVertically(rollSpec) { h ->
                                if (upward) h / 2 else -h / 2
                            },
                            initialContentExit = androidx.compose.animation.fadeOut(
                                com.daymark.app.presentation.motion.DaymarkMotionTokens.specMicro(false),
                            ) + androidx.compose.animation.slideOutVertically(
                                com.daymark.app.presentation.motion.DaymarkMotionTokens.specMicro(false),
                            ) { h ->
                                if (upward) -h / 2 else h / 2
                            },
                            sizeTransform = androidx.compose.animation.SizeTransform(clip = false),
                        )
                    }
                },
                label = "snapshotTile_$label",
            ) { displayValue ->
                Text(
                    text = displayValue,
                    style = DaymarkNumericStatStyle,
                    color = contentColor,
                )
            }
        }
    }
}

@Composable
private fun SummaryPeriodCard(
    periodLabel: String,
    ratio: String,
    rateText: String,
    rateColor: Color,
    modifier: Modifier = Modifier,
) {
    val layoutSpec = rememberDaymarkLayoutSpec()
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(DaymarkRadii.Lg),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(DaymarkBorders.Hairline, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(
                if (layoutSpec.isCompact) 12.dp else DaymarkSpacing.GutterMd,
            ),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = periodLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = ratio,
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = rateText,
                style = MaterialTheme.typography.bodyMedium,
                color = rateColor,
            )
        }
    }
}
