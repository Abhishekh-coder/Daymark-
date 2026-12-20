package com.daymark.app.presentation.screens.tracking

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Policy
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.daymark.app.presentation.components.DaymarkSectionCard
import com.daymark.app.presentation.components.DaymarkSubScreenHeader
import com.daymark.app.presentation.theme.DaymarkMonoTextStyle
import com.daymark.app.presentation.theme.DaymarkSpacing
import com.daymark.app.presentation.theme.LocalDaymarkColors

@Composable
fun StrictTrackingScreen(
    viewModel: StrictTrackingViewModel,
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

    StrictTrackingContent(
        state = state,
        onBack = onBack,
        modifier = modifier,
    )
}

@Composable
fun StrictTrackingContent(
    state: StrictTrackingUiState,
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
                title = "Strict Tracking",
                subtitle = "Unaltered local audit log",
                onBackClick = onBack,
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(DaymarkSpacing.GutterMd),
                verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterLg),
            ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Row(
                            modifier = Modifier.padding(DaymarkSpacing.GutterMd),
                            horizontalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Policy,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = "Missed deadlines are never erased at midnight. Every late completion, miss, and reschedule is preserved in your local history.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
                        ) {
                            StrictMetricCard(
                                label = "ON TIME",
                                labelColor = semantic.success,
                                count = state.onTimeCount.toString(),
                                countColor = MaterialTheme.colorScheme.onSurface,
                                subtitle = state.onTimeSubtitle,
                                modifier = Modifier.weight(1f),
                            )
                            StrictMetricCard(
                                label = "COMPLETED LATE",
                                labelColor = MaterialTheme.colorScheme.secondary,
                                count = state.completedLateCount.toString(),
                                countColor = MaterialTheme.colorScheme.onSurface,
                                subtitle = state.completedLateSubtitle,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
                        ) {
                            StrictMetricCard(
                                label = "MISSED",
                                labelColor = MaterialTheme.colorScheme.error,
                                count = state.currentlyMissedCount.toString(),
                                countColor = MaterialTheme.colorScheme.error,
                                subtitle = state.missedSubtitle,
                                modifier = Modifier.weight(1f),
                            )
                            StrictMetricCard(
                                label = "RESCHEDULED",
                                labelColor = MaterialTheme.colorScheme.primary,
                                count = state.rescheduledEventsCount.toString(),
                                countColor = MaterialTheme.colorScheme.onSurface,
                                subtitle = state.rescheduledSubtitle,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                item {
                    DaymarkSectionCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Daily Completion Rate",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = state.overallCompletionRateText,
                                style = DaymarkMonoTextStyle,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        if (state.recentLogs.isEmpty()) {
                            Text(
                                text = "No completed or missed deadline records yet.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            state.recentLogs.forEach { row ->
                                val rowColor = when {
                                    row.hasMisses -> MaterialTheme.colorScheme.error
                                    row.hasLateOnly -> MaterialTheme.colorScheme.secondary
                                    else -> semantic.success
                                }
                                StrictHistoryRow(row.dateLabel, row.summary, rowColor)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StrictMetricCard(
    label: String,
    labelColor: Color,
    count: String,
    countColor: Color,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = com.daymark.app.presentation.motion.LocalReducedMotion.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(DaymarkSpacing.GutterMd),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(text = label, style = MaterialTheme.typography.labelSmall, color = labelColor)
            androidx.compose.animation.AnimatedContent(
                targetState = count,
                transitionSpec = {
                    androidx.compose.animation.ContentTransform(
                        targetContentEnter = if (reducedMotion) {
                            androidx.compose.animation.EnterTransition.None
                        } else {
                            androidx.compose.animation.fadeIn(
                                com.daymark.app.presentation.motion.DaymarkMotionTokens.specSmall(false),
                            )
                        },
                        initialContentExit = if (reducedMotion) {
                            androidx.compose.animation.ExitTransition.None
                        } else {
                            androidx.compose.animation.fadeOut(
                                com.daymark.app.presentation.motion.DaymarkMotionTokens.specMicro(false),
                            )
                        },
                    )
                },
                label = "strictCount_$label",
            ) { displayCount ->
                Text(text = displayCount, style = MaterialTheme.typography.headlineLarge, color = countColor)
            }
            Text(
                text = subtitle,
                style = DaymarkMonoTextStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StrictHistoryRow(dateLabel: String, summary: String, summaryColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = dateLabel,
            style = DaymarkMonoTextStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = summary,
            style = DaymarkMonoTextStyle,
            color = summaryColor,
        )
    }
}
