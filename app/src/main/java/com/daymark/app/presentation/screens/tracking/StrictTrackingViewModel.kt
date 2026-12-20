package com.daymark.app.presentation.screens.tracking

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.daymark.app.core.datetime.DaymarkTimeProvider
import com.daymark.app.domain.engine.StrictDailyAuditRow
import com.daymark.app.domain.engine.TrackingEngine
import com.daymark.app.domain.repository.AnalyticsRepository
import com.daymark.app.domain.repository.TaskRepository
import com.daymark.app.domain.usecase.ReconcileStrictTrackingUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

data class StrictTrackingAuditLogUi(
    val dateLabel: String,
    val summary: String,
    val hasMisses: Boolean,
    val hasLateOnly: Boolean,
)

data class StrictTrackingUiState(
    val onTimeCount: Int = 0,
    val onTimeSubtitle: String = "0.0% of total",
    val completedLateCount: Int = 0,
    val completedLateSubtitle: String = "0.0% of total",
    val currentlyMissedCount: Int = 0,
    val missedSubtitle: String = "0.0% of total",
    val rescheduledEventsCount: Int = 0,
    val rescheduledSubtitle: String = "0 recorded events",
    val overallCompletionRateText: String = "0.0%",
    val recentLogs: List<StrictTrackingAuditLogUi> = emptyList(),
)

@HiltViewModel
class StrictTrackingViewModel @Inject constructor(
    taskRepository: TaskRepository,
    analyticsRepository: AnalyticsRepository,
    private val trackingEngine: TrackingEngine,
    private val reconcileStrictTrackingUseCase: ReconcileStrictTrackingUseCase,
    private val timeProvider: DaymarkTimeProvider,
) : ViewModel() {

    private val timeTick = MutableStateFlow(0L)
    private val dateFormatter = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH)

    val uiState: StateFlow<StrictTrackingUiState> = combine(
        taskRepository.observeAllOccurrencesIncludingArchived(),
        analyticsRepository.observeAllEvents(),
        analyticsRepository.observeAllSnapshots(),
        timeTick,
    ) { occurrences, events, snapshots, _ ->
        val nowZoned = timeProvider.nowZoned()
        val summary = trackingEngine.computeStrictTrackingSummary(
            occurrencesIncludingArchived = occurrences,
            allEvents = events,
            snapshots = snapshots,
            nowZoned = nowZoned,
        )

        val missedSub = if (summary.historicalMissedEventsCount > summary.currentlyMissedCount) {
            "${formatPct(summary.missedPercent)} · ${summary.historicalMissedEventsCount} logged"
        } else {
            "${formatPct(summary.missedPercent)} of total"
        }

        val rescheduledSub = when (summary.rescheduledEventsCount) {
            0 -> "No reschedules logged"
            1 -> "1 reschedule event"
            else -> "${summary.rescheduledEventsCount} reschedule events"
        }

        StrictTrackingUiState(
            onTimeCount = summary.onTimeCount,
            onTimeSubtitle = "${formatPct(summary.onTimePercent)} of total",
            completedLateCount = summary.completedLateCount,
            completedLateSubtitle = "${formatPct(summary.completedLatePercent)} of total",
            currentlyMissedCount = summary.currentlyMissedCount,
            missedSubtitle = missedSub,
            rescheduledEventsCount = summary.rescheduledEventsCount,
            rescheduledSubtitle = rescheduledSub,
            overallCompletionRateText = formatPct(summary.overallCompletionRatePercent),
            recentLogs = summary.recentDailyLogs.map { it.toUiRow() },
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = StrictTrackingUiState(),
    )

    init {
        refresh()
    }

    fun refresh() {
        timeTick.update { it + 1L }
        viewModelScope.launch {
            reconcileStrictTrackingUseCase()
        }
    }

    private fun StrictDailyAuditRow.toUiRow(): StrictTrackingAuditLogUi {
        val statusSummary = when {
            missedCount > 0 -> "$missedCount missed · $completionPercent%"
            lateCount > 0 -> "$lateCount late · $completionPercent%"
            rescheduledCount > 0 -> "$rescheduledCount rescheduled · $completionPercent%"
            else -> "0 missed · $completionPercent%"
        }
        return StrictTrackingAuditLogUi(
            dateLabel = dateLocal.format(dateFormatter),
            summary = statusSummary,
            hasMisses = missedCount > 0,
            hasLateOnly = missedCount == 0 && (lateCount > 0 || rescheduledCount > 0),
        )
    }

    private fun formatPct(value: Float): String = String.format(Locale.ENGLISH, "%.1f%%", value)
}
